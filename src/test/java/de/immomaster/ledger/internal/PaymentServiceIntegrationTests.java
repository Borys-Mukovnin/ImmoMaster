package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.IbanCipher;
import de.immomaster.ledger.PaymentRecordedEvent;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** F-21 payments and lease suggestion on {@code ledger/payments.sql}; every test is rolled back. */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PaymentServiceIntegrationTests.KEY)
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@Sql("/ledger/payments.sql")
class PaymentServiceIntegrationTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN_A = "DE89370400440532013000";
  private static final String IBAN_B = "DE02120300000000202051";
  private static final String IBAN_DRAFT = "GB82WEST12345698765432";
  private static final String IBAN_FORMER = "DE75512108001245126199";
  private static final String IBAN_UNKNOWN = "NL91ABNA0417164300";
  private static final LocalDate MARCH = LocalDate.of(2025, 3, 3);

  @Autowired PaymentService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  @BeforeEach
  void setIbans() {
    IbanCipher cipher = IbanCipher.fromBase64(KEY);
    jdbc.update("UPDATE person SET iban = ? WHERE id = 8021", cipher.encrypt(IBAN_A));
    jdbc.update("UPDATE person SET iban = ? WHERE id = 8022", cipher.encrypt(IBAN_B));
    jdbc.update("UPDATE person SET iban = ? WHERE id = 8023", cipher.encrypt(IBAN_DRAFT));
    jdbc.update("UPDATE person SET iban = ? WHERE id = 8024", cipher.encrypt(IBAN_FORMER));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName(
      "F-21: a lease number in the remittance information wins, case and punctuation ignored")
  void suggestsByLeaseNumber() {
    assertThat(service.suggestLeases(IBAN_A, "Miete März, Vertrag v-p-002.", MARCH))
        .extracting(LeaseSuggestion::leaseId, LeaseSuggestion::reason)
        .containsExactly(tuple(8032L, LeaseSuggestion.Reason.LEASE_NUMBER));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-21: otherwise the payer IBAN suggests the leases running on the payment date")
  void suggestsByIban() {
    assertThat(service.suggestLeases("de89 3704 0044 0532 0130 00", "Miete März", MARCH))
        .as("ended lease V-P-OLD is not suggested")
        .extracting(LeaseSuggestion::leaseId, LeaseSuggestion::leaseNumber, LeaseSuggestion::reason)
        .containsExactly(tuple(8031L, "V-P-001", LeaseSuggestion.Reason.IBAN));
    assertThat(service.suggestLeases(IBAN_A, null, LocalDate.of(2024, 6, 3)))
        .extracting(LeaseSuggestion::leaseId)
        .containsExactly(8034L);
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-21: a former tenant paying arrears after the lease end still gets the lease")
  void suggestsEndedLeaseAsFallback() {
    assertThat(service.suggestLeases(IBAN_FORMER, "Nachzahlung", MARCH))
        .extracting(LeaseSuggestion::leaseId, LeaseSuggestion::reason)
        .containsExactly(tuple(8036L, LeaseSuggestion.Reason.IBAN));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName(
      "F-21: an IBAN of two leases is ambiguous (both suggested); nothing matching -> empty")
  void ambiguousAndNone() {
    assertThat(service.suggestLeases(IBAN_B, "", MARCH))
        .extracting(LeaseSuggestion::leaseId)
        .containsExactlyInAnyOrder(8032L, 8033L);
    assertThat(service.suggestLeases(IBAN_UNKNOWN, "Miete 03/2025", MARCH)).isEmpty();
    assertThat(service.suggestLeases(IBAN_DRAFT, "Miete #V-P-009", MARCH))
        .as("drafts never, neither by number nor by IBAN")
        .isEmpty();
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-21: a recorded payment is stored with encrypted IBAN and publishes an event")
  void recordsPayment() {
    long id =
        service.record(
            new PaymentInput(
                MARCH, new BigDecimal("625.00"), "de89 3704 0044 0532 0130 00", " Miete ", 8031L));

    PaymentView view = service.findById(id).orElseThrow();
    assertThat(view.amount()).isEqualTo(Money.of("625"));
    assertThat(view.payerIban()).isEqualTo("DE89 3704 0044 0532 0130 00");
    assertThat(view.remittanceInfo()).isEqualTo("Miete");
    assertThat(view.leaseId()).isEqualTo(8031L);
    assertThat(view.source()).isEqualTo("MANUAL");
    assertThat(jdbc.queryForObject("SELECT payer_iban FROM payment WHERE id = ?", String.class, id))
        .startsWith("v1:");
    assertThat(events.stream(PaymentRecordedEvent.class))
        .containsExactly(new PaymentRecordedEvent(id, 8031L));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-21/BR-06/BR-11: invalid IBAN, amount <= 0 and more than 2 decimals are rejected")
  void validation() {
    assertThatThrownBy(() ->
            service.record(
                new PaymentInput(
                    MARCH, new BigDecimal("10"), "DE89370400440532013001", null, null)))
        .isInstanceOf(ConstraintViolationException.class)
        .satisfies(e -> assertThat(messages(e)).containsExactly("Bitte eine gültige IBAN angeben"));
    assertThatThrownBy(
            () -> service.record(new PaymentInput(MARCH, BigDecimal.ZERO, null, null, null)))
        .satisfies(
            e -> assertThat(messages(e)).containsExactly("Der Betrag muss größer als 0 sein."));
    assertThatThrownBy(() ->
            service.record(new PaymentInput(MARCH, new BigDecimal("1.005"), null, null, null)))
        .satisfies(e ->
            assertThat(messages(e)).containsExactly("Bitte höchstens 2 Nachkommastellen angeben."));
    assertThatThrownBy(
            () -> service.record(new PaymentInput(null, new BigDecimal("1"), null, null, null)))
        .satisfies(
            e -> assertThat(messages(e)).containsExactly("Bitte das Zahlungsdatum angeben."));
    assertThatThrownBy(
            () -> service.record(new PaymentInput(MARCH, new BigDecimal("1"), null, null, 8035L)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Entwurf");
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName(
      "F-21/UC-07 2a: an open payment is listed and assigned later, once and with its version")
  void openPaymentClarification() {
    long id =
        service.record(new PaymentInput(MARCH, new BigDecimal("99.90"), null, "unklar", null));
    PaymentView open =
        service.openPayments().stream().filter(p -> p.id() == id).findFirst().orElseThrow();
    assertThat(open.leaseId()).isNull();

    assertThatThrownBy(() -> service.assign(id, 8031L, open.version() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> service.assign(id, -1L, open.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der Vertrag wurde nicht gefunden.");
    assertThatThrownBy(() -> service.assign(id, 8035L, open.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Entwurf");
    service.assign(id, 8031L, open.version());

    assertThat(service.openPayments()).extracting(PaymentView::id).doesNotContain(id);
    assertThat(events.stream(PaymentRecordedEvent.class))
        .containsExactly(new PaymentRecordedEvent(id, null), new PaymentRecordedEvent(id, 8031L));
    long version = service.findById(id).orElseThrow().version();
    assertThatThrownBy(() -> service.assign(id, 8032L, version))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Zahlung ist bereits einem Vertrag zugeordnet.");
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName(
      "F-21/3.3.1: MANAGEMENT reads payments with a masked IBAN, may not record or look up")
  void managementReadsMasked() {
    jdbc.update(
        "INSERT INTO payment (payment_date, amount, payer_iban, source) VALUES (?, 10, ?, 'MANUAL')",
        MARCH,
        IbanCipher.fromBase64(KEY).encrypt(IBAN_A));

    assertThat(service.openPayments())
        .filteredOn(p -> p.paymentDate().equals(MARCH))
        .extracting(PaymentView::payerIban)
        .contains("DE** … 3000")
        .doesNotContain("DE89 3704 0044 0532 0130 00");
    assertThatThrownBy(
            () -> service.record(new PaymentInput(MARCH, BigDecimal.ONE, null, null, null)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.assign(1, 8031L, 0)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.suggestLeases(IBAN_A, null, MARCH))
        .as("would reveal which lease an IBAN belongs to")
        .isInstanceOf(AccessDeniedException.class);
  }

  private static java.util.List<String> messages(Throwable e) {
    return ((ConstraintViolationException) e)
        .getConstraintViolations().stream().map(ConstraintViolation::getMessage).toList();
  }
}
