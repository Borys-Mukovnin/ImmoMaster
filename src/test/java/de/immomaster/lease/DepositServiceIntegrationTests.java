package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** {@link DepositService} on {@code lease/deposit.sql} (F-14, BR-05, E-22, T-22). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/deposit.sql")
@WithMockUser(roles = "CLERK")
class DepositServiceIntegrationTests {

  private static final long RESIDENTIAL = 7731;
  private static final long GARAGE = 7732;
  private static final long DRAFT = 7733;
  private static final long WITH_DEPOSIT = 7734;
  private static final LocalDate JAN = LocalDate.of(2025, 1, 1);

  @Autowired DepositService deposits;
  @Autowired JdbcTemplate jdbc;
  @PersistenceContext EntityManager em;

  private void nextCall() {
    em.flush();
    em.clear();
  }

  private long version(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  private static DepositData cash(String amount, String reason) {
    return new DepositData(DepositType.CASH, Money.of(amount), List.of(), null, null, null, reason);
  }

  private LeaseSaveResult save(long leaseId, DepositData data) {
    LeaseSaveResult result = deposits.saveDeposit(leaseId, version(leaseId), data);
    nextCall();
    return result;
  }

  @Test
  @DisplayName(
      "BR-05, E-22: the limit is 3 base rents at the lease start, without later rent, additional"
          + " rent or prepayments")
  void limitFromStartRent() {
    assertThat(deposits.depositLimit(RESIDENTIAL)).contains(Money.of("1500"));
  }

  @Test
  @DisplayName("BR-05: garage and parking leases have no deposit limit")
  void noLimitForGarage() {
    assertThat(deposits.depositLimit(GARAGE)).isEmpty();
    LeaseSaveResult result = save(GARAGE, cash("1000", null));
    assertThat(result.warnings()).isEmpty();
  }

  @Test
  @DisplayName("T-22: base rent 500 €, deposit 1,500 € is saved without a hint")
  void atLimitWithoutHint() {
    LeaseSaveResult result = save(RESIDENTIAL, cash("1500", "überflüssig"));

    assertThat(result.warnings()).isEmpty();
    DepositDetails deposit = deposits.deposit(RESIDENTIAL).orElseThrow();
    assertThat(deposit.amount()).isEqualTo(Money.of("1500"));
    assertThat(deposit.depositType()).isEqualTo(DepositType.CASH);
    assertThat(deposit.excessReason()).as("no reason needed at the limit").isNull();
  }

  @Test
  @DisplayName("T-22, BR-05: 1,800 € without a reason is rejected with a warning naming the limit")
  void aboveLimitNeedsReason() {
    long before = version(RESIDENTIAL);
    assertThatThrownBy(() -> deposits.saveDeposit(RESIDENTIAL, before, cash("1800", "  ")))
        .isInstanceOf(DepositAboveLimitException.class)
        .hasMessage(
            "Die Kaution von 1.800,00 € übersteigt 3 Nettokaltmieten (1.500,00 €, § 551 Abs. 1"
                + " BGB). Speichern ist nur mit Begründung möglich.")
        .extracting(e -> ((DepositAboveLimitException) e).limit())
        .isEqualTo(Money.of("1500"));
    nextCall();
    assertThat(deposits.deposit(RESIDENTIAL)).isEmpty();
  }

  @Test
  @DisplayName("T-22, BR-05: 1,800 € with a reason is saved and returns the warning")
  void aboveLimitWithReason() {
    LeaseSaveResult result = save(RESIDENTIAL, cash("1800", "Vereinbart wegen Einbauküche"));

    assertThat(result.warnings())
        .containsExactly(
            "Hinweis: Die Kaution von 1.800,00 € übersteigt 3 Nettokaltmieten (1.500,00 €, § 551"
                + " Abs. 1 BGB). Gespeichert mit Begründung.");
    assertThat(deposits.deposit(RESIDENTIAL).orElseThrow().excessReason())
        .isEqualTo("Vereinbart wegen Einbauküche");
  }

  @Test
  @DisplayName("F-14: payments in instalments, refund and offset note are stored and replaced")
  void paymentsAndRefund() {
    DepositData data =
        new DepositData(
            DepositType.DEPOSIT_ACCOUNT,
            Money.of("1500"),
            List.of(
                new DepositPaymentData(LocalDate.of(2025, 3, 1), Money.of("500")),
                new DepositPaymentData(JAN, Money.of("500")),
                new DepositPaymentData(LocalDate.of(2025, 2, 1), Money.of("500"))),
            LocalDate.of(2026, 1, 15),
            Money.of("1350"),
            "150 € für Malerarbeiten einbehalten",
            null);
    save(RESIDENTIAL, data);

    DepositDetails stored = deposits.deposit(RESIDENTIAL).orElseThrow();
    assertThat(stored.depositType()).isEqualTo(DepositType.DEPOSIT_ACCOUNT);
    assertThat(stored.payments())
        .extracting(DepositPaymentData::receivedOn)
        .containsExactly(JAN, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 3, 1));
    assertThat(stored.received()).isEqualTo(Money.of("1500"));
    assertThat(stored.refundDate()).isEqualTo(LocalDate.of(2026, 1, 15));
    assertThat(stored.refundAmount()).isEqualTo(Money.of("1350"));
    assertThat(stored.offsetNote()).isEqualTo("150 € für Malerarbeiten einbehalten");

    save(
        RESIDENTIAL,
        new DepositData(
            DepositType.DEPOSIT_ACCOUNT,
            Money.of("1500"),
            List.of(new DepositPaymentData(JAN, Money.of("1500"))),
            null,
            null,
            null,
            null));
    DepositDetails changed = deposits.deposit(RESIDENTIAL).orElseThrow();
    assertThat(changed.payments()).hasSize(1);
    assertThat(changed.refundDate()).isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM deposit WHERE lease_id = ?", Long.class, RESIDENTIAL))
        .as("one deposit per lease")
        .isEqualTo(1);
  }

  @Test
  @DisplayName("F-14: an existing deposit is loaded and changed, not duplicated")
  void changesExisting() {
    DepositDetails existing = deposits.deposit(WITH_DEPOSIT).orElseThrow();
    assertThat(existing.received()).isEqualTo(Money.of("1400"));

    save(WITH_DEPOSIT, cash("2000", null));

    assertThat(deposits.deposit(WITH_DEPOSIT).orElseThrow().amount()).isEqualTo(Money.of("2000"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM deposit WHERE lease_id = ?", Long.class, WITH_DEPOSIT))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("F-14: payments above the deposit amount are saved with a hint")
  void paymentsAboveAmount() {
    LeaseSaveResult result =
        save(
            RESIDENTIAL,
            new DepositData(
                DepositType.CASH,
                Money.of("1000"),
                List.of(new DepositPaymentData(JAN, Money.of("1200"))),
                null,
                null,
                null,
                null));
    assertThat(result.warnings())
        .containsExactly(
            "Hinweis: Die Eingänge (1.200,00 €) übersteigen den Kautionsbetrag (1.000,00 €).");
  }

  @Test
  @DisplayName("F-14: missing type, zero amount, incomplete payments and refunds are rejected")
  void invalidInput() {
    long v = version(RESIDENTIAL);
    assertThatThrownBy(() ->
            deposits.saveDeposit(
                RESIDENTIAL,
                v,
                new DepositData(null, Money.of("100"), List.of(), null, null, null, null)))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Bitte die Kautionsart wählen.");
    assertThatThrownBy(() -> deposits.saveDeposit(RESIDENTIAL, v, cash("0", null)))
        .hasMessage("Der Kautionsbetrag muss größer als 0 € sein.");
    assertThatThrownBy(() ->
            deposits.saveDeposit(
                RESIDENTIAL,
                v,
                new DepositData(
                    DepositType.CASH,
                    Money.of("100"),
                    List.of(new DepositPaymentData(null, Money.of("100"))),
                    null,
                    null,
                    null,
                    null)))
        .hasMessage("Bitte bei jedem Eingang Datum und Betrag angeben.");
    assertThatThrownBy(() ->
            deposits.saveDeposit(
                RESIDENTIAL,
                v,
                new DepositData(
                    DepositType.CASH, Money.of("100"), List.of(), JAN, null, null, null)))
        .hasMessage("Für die Rückzahlung bitte Datum und Betrag angeben.");
    assertThatThrownBy(() ->
            deposits.saveDeposit(
                RESIDENTIAL,
                v,
                new DepositData(
                    DepositType.CASH,
                    Money.of("100"),
                    List.of(),
                    LocalDate.of(2024, 12, 31),
                    Money.of("100"),
                    null,
                    null)))
        .hasMessage("Die Rückzahlung kann nicht vor dem Mietbeginn liegen.");
  }

  @Test
  @DisplayName("BR-05: at or below the limit a given reason is not stored")
  void reasonDroppedAtLimit() {
    save(RESIDENTIAL, cash("1500", "unnötig"));
    assertThat(deposits.deposit(RESIDENTIAL).orElseThrow().excessReason()).isNull();
  }

  @Test
  @DisplayName("F-14: a refund above the received payments is saved with a hint")
  void refundAboveReceived() {
    LeaseSaveResult result =
        save(
            RESIDENTIAL,
            new DepositData(
                DepositType.CASH,
                Money.of("1000"),
                List.of(new DepositPaymentData(JAN, Money.of("800"))),
                LocalDate.of(2026, 1, 15),
                Money.of("900"),
                null,
                null));
    assertThat(result.warnings())
        .containsExactly(
            "Hinweis: Die Rückzahlung (900,00 €) ist höher als die eingegangene Kaution"
                + " (800,00 €).");
  }

  @Test
  @DisplayName("F-82: anonymized leases get no deposit changes")
  void anonymizedRejected() {
    jdbc.update("UPDATE lease SET anonymized_on = '2026-01-01' WHERE id = ?", WITH_DEPOSIT);
    assertThat(deposits.depositEditable(WITH_DEPOSIT)).isFalse();
    assertThat(deposits.depositEditable(RESIDENTIAL)).isTrue();
    assertThatThrownBy(
            () -> deposits.saveDeposit(WITH_DEPOSIT, version(WITH_DEPOSIT), cash("100", null)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("ist anonymisiert");
  }

  @Test
  @DisplayName("F-14: drafts get no deposit; the wizard offers it after creating the lease")
  void draftRejected() {
    assertThat(deposits.depositEditable(DRAFT)).isFalse();
    assertThatThrownBy(() -> deposits.saveDeposit(DRAFT, version(DRAFT), cash("100", null)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("ist ein Entwurf");
  }

  @Test
  @DisplayName("F-85: a save with an outdated version is rejected")
  void outdatedVersion() {
    long loaded = version(RESIDENTIAL);
    save(RESIDENTIAL, cash("1000", null));
    assertThat(version(RESIDENTIAL)).isGreaterThan(loaded);

    assertThatThrownBy(() -> deposits.saveDeposit(RESIDENTIAL, loaded, cash("1200", null)))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-14: management may read the deposit but not save it")
  void managementReadOnly() {
    assertThat(deposits.deposit(WITH_DEPOSIT)).isPresent();
    assertThatThrownBy(
            () -> deposits.saveDeposit(RESIDENTIAL, version(RESIDENTIAL), cash("1", null)))
        .isInstanceOf(AccessDeniedException.class);
  }
}
