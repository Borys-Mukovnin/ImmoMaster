package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.ledger.SettlementBooking;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-25/F-43 on {@code ledger/settlement-booking.sql}: prepayments 100/month in 2025, nine of them
 * paid (VZ_SOLL 1,200, VZ_IST 900). Rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/ledger/settlement-booking.sql")
@WithMockUser(roles = "CLERK")
class SettlementBookingIntegrationTests {

  private static final long LEASE = 8321;
  private static final long PERIOD = 77;
  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);
  private static final LocalDate DUE = LocalDate.of(2026, 7, 31);

  @Autowired LedgerService ledger;
  @Autowired MonthlyChargeService monthlyCharges;
  @Autowired PaymentService paymentService;
  @Autowired ChargeRepository charges;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

  @BeforeEach
  void yearWithNinePaidPrepayments() {
    monthlyCharges.generateFor(LEASE, YearMonth.of(2025, 12));
    for (int month = 1; month <= 9; month++) {
      paymentService.record(
          new PaymentInput(LocalDate.of(2025, month, 5), new BigDecimal("100"), null, null, LEASE));
    }
  }

  @Test
  @DisplayName("F-43/R-10: VZ_SOLL 1,200 and VZ_IST 900 per type; other types are zero")
  void prepayments() {
    assertThat(ledger.prepaymentsFor(LEASE, YEAR_2025))
        .extracting(PrepaymentSummary::type, PrepaymentSummary::due, PrepaymentSummary::paid)
        .containsExactly(
            tuple(ChargeType.PREPAYMENT_OPERATING, Money.of("1200"), Money.of("900")),
            tuple(ChargeType.PREPAYMENT_HEATING, Money.ZERO, Money.ZERO),
            tuple(ChargeType.PREPAYMENT_UTILITIES, Money.ZERO, Money.ZERO));
  }

  @Test
  @DisplayName("F-43: a period of six months only counts prepayments of its months")
  void partialPeriod() {
    DateRange firstHalf = DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30));

    assertThat(ledger.prepaymentsFor(LEASE, firstHalf).get(0))
        .extracting(PrepaymentSummary::due, PrepaymentSummary::paid)
        .containsExactly(Money.of("600"), Money.of("600"));
  }

  @Test
  @DisplayName(
      "F-25/T-14: share 1,000, VZ_IST 900 -> receivable 100; the 300 open prepayments are closed")
  void t14Receivable() {
    ledger.bookSettlementResult(booking(1, "-100"));

    assertThat(ofOrigin(ChargeOrigin.SETTLEMENT))
        .extracting(Charge::getChargeType, Charge::getMonth, Charge::getAmount)
        .containsExactlyInAnyOrder(
            tuple(ChargeType.SETTLEMENT_BALANCE, YearMonth.of(2026, 7), Money.of("100")),
            tuple(ChargeType.PREPAYMENT_OPERATING, YearMonth.of(2025, 10), Money.of("-100")),
            tuple(ChargeType.PREPAYMENT_OPERATING, YearMonth.of(2025, 11), Money.of("-100")),
            tuple(ChargeType.PREPAYMENT_OPERATING, YearMonth.of(2025, 12), Money.of("-100")));
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2026, 8, 1)).total())
        .as("the tenant owes 100, not 400")
        .isEqualTo(Money.of("100"));
    assertThat(ledger.prepaymentsFor(LEASE, YEAR_2025).get(0))
        .as("the period's own booking is ignored, so a re-release sees the same values")
        .extracting(PrepaymentSummary::due, PrepaymentSummary::paid)
        .containsExactly(Money.of("1200"), Money.of("900"));
  }

  @Test
  @DisplayName("F-25: a credit becomes a credit note; the balance shows it in the tenant's favour")
  void creditNote() {
    ledger.bookSettlementResult(booking(1, "100"));

    LeaseBalance balance = ledger.balancesFor(8301, LocalDate.of(2026, 8, 1)).get(0);
    assertThat(balance.arrears()).isEqualTo(Money.ZERO);
    assertThat(balance.balance())
        .as("paid 900 - due (1,200 - 300 closed - 100)")
        .isEqualTo(Money.of("100"));
  }

  @Test
  @DisplayName(
      "F-25/F-46: the same release again is a no-op; another balance or an older one fails")
  void idempotentPerRelease() {
    ledger.bookSettlementResult(booking(2, "-100"));
    int count = charges.findByLease(LEASE).size();

    ledger.bookSettlementResult(booking(2, "-100"));
    assertThat(charges.findByLease(LEASE)).hasSize(count);
    assertThatThrownBy(() -> ledger.bookSettlementResult(booking(2, "-90")))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> ledger.bookSettlementResult(booking(1, "-100")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("F-25/F-46: a re-release books only the difference; result 0 keeps the closing")
  void reRelease() {
    ledger.bookSettlementResult(booking(1, "-100"));
    ledger.bookSettlementResult(booking(2, "-60"));

    assertThat(balanceLines())
        .extracting(Charge::getAmount, Charge::getReleaseNumber)
        .containsExactly(tuple(Money.of("100"), 1), tuple(Money.of("-40"), 2));
    assertThat(closingLines()).as("closing unchanged: same open prepayments").hasSize(3);

    ledger.bookSettlementResult(booking(3, "0"));
    assertThat(sum(balanceLines())).isEqualTo(Money.ZERO);
    assertThat(sum(closingLines())).isEqualTo(Money.of("-300"));
  }

  @Test
  @DisplayName("F-25/F-46: reversing a lease taken out of the period reopens its prepayments")
  void reversal() {
    ledger.bookSettlementResult(booking(1, "-100"));

    ledger.reverseSettlementResult(LEASE, PERIOD, 2);

    assertThat(sum(balanceLines())).isEqualTo(Money.ZERO);
    assertThat(sum(closingLines())).isEqualTo(Money.ZERO);
    LocalDate reversedOn =
        LocalDate.now(java.time.ZoneId.of("Europe/Berlin")); // due date of the reversal
    assertThat(ledger.arrearsFor(LEASE, reversedOn).total())
        .as("the 300 open prepayments are arrears again, the receivable is gone")
        .isEqualTo(Money.of("300"));
    int count = charges.findByLease(LEASE).size();
    ledger.reverseSettlementResult(LEASE, PERIOD, 2);
    assertThat(charges.findByLease(LEASE)).as("same release again").hasSize(count);
  }

  @Test
  @DisplayName("F-46: a release that books nothing is still recorded, so a replay can't change it")
  void releaseWithoutLinesIsRecorded() {
    for (int month = 10; month <= 12; month++) {
      paymentService.record(
          new PaymentInput(LocalDate.of(2025, month, 5), new BigDecimal("100"), null, null, LEASE));
    }
    ledger.bookSettlementResult(booking(1, "0"));
    assertThat(ofOrigin(ChargeOrigin.SETTLEMENT)).isEmpty();

    ledger.bookSettlementResult(booking(1, "0"));
    assertThatThrownBy(() -> ledger.bookSettlementResult(booking(1, "-10")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("F-43/rule 3: the period's own credit note never counts as VZ_IST")
  void ownCreditNoteIgnored() {
    for (int month = 10; month <= 12; month++) {
      paymentService.record(
          new PaymentInput(LocalDate.of(2025, month, 5), new BigDecimal("100"), null, null, LEASE));
    }
    ledger.bookSettlementResult(booking(1, "200"));
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)"
            + " VALUES (?, '2025-12-01', '2026-09-01', 'PREPAYMENT_OPERATING', 100, 'CORRECTION')",
        LEASE);

    assertThat(ledger.prepaymentsFor(LEASE, YEAR_2025).get(0))
        .extracting(PrepaymentSummary::due, PrepaymentSummary::paid)
        .containsExactly(Money.of("1300"), Money.of("1200"));
  }

  private List<Charge> closingLines() {
    return ofOrigin(ChargeOrigin.SETTLEMENT).stream()
        .filter(c -> c.getChargeType() == ChargeType.PREPAYMENT_OPERATING)
        .toList();
  }

  private static Money sum(List<Charge> lines) {
    return Money.sum(lines.stream().map(Charge::getAmount).toList());
  }

  private SettlementBooking booking(int release, String balance) {
    return new SettlementBooking(LEASE, PERIOD, release, YEAR_2025, Money.of(balance), DUE);
  }

  private List<Charge> ofOrigin(ChargeOrigin origin) {
    return charges.findByLease(LEASE).stream().filter(c -> c.getOrigin() == origin).toList();
  }

  private List<Charge> balanceLines() {
    return ofOrigin(ChargeOrigin.SETTLEMENT).stream()
        .filter(c -> c.getChargeType() == ChargeType.SETTLEMENT_BALANCE)
        .sorted(java.util.Comparator.comparing(Charge::getReleaseNumber))
        .toList();
  }
}
