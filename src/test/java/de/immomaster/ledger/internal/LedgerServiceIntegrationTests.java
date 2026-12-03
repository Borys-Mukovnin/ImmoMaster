package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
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
 * F-23/R-14 ledger read API on {@code ledger/allocation.sql} (lease from 01.10.2025: base rent 500,
 * prepayment 150; October due 06.10., November due 05.11.). Rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/ledger/allocation.sql")
@WithMockUser(roles = "CLERK")
class LedgerServiceIntegrationTests {

  private static final long PROPERTY = 8101;
  private static final long LEASE = 8121;

  @Autowired LedgerService ledger;
  @Autowired MonthlyChargeService chargeService;
  @Autowired PaymentService paymentService;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

  @BeforeEach
  void octoberAndNovemberWithT20Payment() {
    chargeService.generateFor(LEASE, YearMonth.of(2025, 11));
    pay("2025-10-06", "600", null);
  }

  @Test
  @DisplayName("F-23/T-20: balance at 31.10.: due 650, paid 600, arrears 50 € base rent")
  void t20Totals() {
    LocalDate endOfOctober = LocalDate.of(2025, 10, 31);

    assertThat(ledger.balancesFor(PROPERTY, endOfOctober))
        .extracting(
            LeaseBalance::leaseId, LeaseBalance::due, LeaseBalance::paid, LeaseBalance::arrears)
        .containsExactly(tuple(LEASE, Money.of("650"), Money.of("600"), Money.of("50")));
    Arrears arrears = ledger.arrearsFor(LEASE, endOfOctober);
    assertThat(arrears.items())
        .extracting(ArrearsItem::month, ArrearsItem::type, ArrearsItem::due, ArrearsItem::paid)
        .containsExactly(
            tuple(YearMonth.of(2025, 10), ChargeType.BASE_RENT, Money.of("500"), Money.of("450")));
    assertThat(arrears.oldestOpenDueDate()).contains(LocalDate.of(2025, 10, 6));
  }

  @Test
  @DisplayName("F-23/R-14: charges not yet due don't count; due on the reference date they do")
  void notYetDue() {
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2025, 11, 4)).total())
        .isEqualTo(Money.of("50"));
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2025, 11, 5)).total())
        .isEqualTo(Money.of("700"));
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2025, 9, 30)).isEmpty()).isTrue();
    assertThat(ledger.balancesFor(PROPERTY, LocalDate.of(2025, 9, 30))).isEmpty();
  }

  @Test
  @DisplayName("R-14/rule 1: a correction is its own arrears item, counted only from its due date")
  void correctionWithOwnDueDate() {
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)"
            + " VALUES (?, '2025-10-01', '2026-01-15', 'BASE_RENT', 25, 'CORRECTION')",
        LEASE);

    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2026, 1, 14)).items())
        .extracting(ArrearsItem::month, ArrearsItem::dueDate)
        .doesNotContain(tuple(YearMonth.of(2025, 10), LocalDate.of(2026, 1, 15)));
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2026, 1, 15)).items())
        .extracting(ArrearsItem::month, ArrearsItem::dueDate, ArrearsItem::due)
        .contains(
            tuple(YearMonth.of(2025, 10), LocalDate.of(2025, 10, 6), Money.of("500")),
            tuple(YearMonth.of(2025, 10), LocalDate.of(2026, 1, 15), Money.of("25")));
  }

  @Test
  @DisplayName("R-14/rule 4: a credit (negative charge) due after the reference date isn't applied")
  void creditAfterReferenceDate() {
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin)"
            + " VALUES (?, '2025-10-01', '2025-12-10', 'BASE_RENT', -50, 'CORRECTION')",
        LEASE);

    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2025, 10, 31)).total())
        .isEqualTo(Money.of("50"));
    assertThat(ledger.arrearsFor(LEASE, LocalDate.of(2025, 12, 10)).items())
        .as("the -50 now reduces October's base rent")
        .noneMatch(i -> i.month().equals(YearMonth.of(2025, 10)));
  }

  @Test
  @DisplayName("F-23/R-14: a later payment doesn't reduce past arrears; totals agree")
  void referenceDateIgnoresLaterPayments() {
    pay("2025-11-20", "650", null);

    LocalDate before = LocalDate.of(2025, 11, 10);
    LocalDate after = LocalDate.of(2025, 11, 30);
    assertThat(ledger.arrearsFor(LEASE, before).total()).isEqualTo(Money.of("700"));
    assertThat(ledger.arrearsFor(LEASE, after).total()).isEqualTo(Money.of("50"));
    assertThat(ledger.arrearsOfProperty(PROPERTY, after))
        .singleElement()
        .satisfies(a ->
            assertThat(a.total()).isEqualTo(ledger.balancesFor(PROPERTY, after).get(0).arrears()));
  }

  @Test
  @DisplayName("F-62: income per month: received, due and paid; 12 months")
  void incomeByMonth() {
    pay("2025-11-20", "650", null);

    List<MonthlyIncome> income = ledger.incomeByMonth(PROPERTY, Year.of(2025));

    assertThat(income).hasSize(12);
    assertThat(income.get(9))
        .extracting(MonthlyIncome::received, MonthlyIncome::due, MonthlyIncome::paid)
        .containsExactly(Money.of("600"), Money.of("650"), Money.of("650"));
    assertThat(income.get(10))
        .extracting(MonthlyIncome::received, MonthlyIncome::due, MonthlyIncome::paid)
        .containsExactly(Money.of("650"), Money.of("650"), Money.of("600"));
    assertThat(income.get(0).due()).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-62: income counts a payment in the month and year of its payment date")
  void incomeMonthBoundaries() {
    pay("2025-10-31", "10", null);
    pay("2025-11-01", "20", null);
    pay("2026-01-01", "40", null);

    List<MonthlyIncome> income2025 = ledger.incomeByMonth(PROPERTY, Year.of(2025));
    assertThat(income2025)
        .extracting(MonthlyIncome::received)
        .as("October has the fixture's 600 plus the 10 of the 31st")
        .containsSequence(Money.of("610"), Money.of("20"), Money.ZERO);
    assertThat(ledger.incomeByMonth(PROPERTY, Year.of(2026)).get(0).received())
        .isEqualTo(Money.of("40"));
  }

  @Test
  @DisplayName("F-23/F-62: a first rent paid before the lease starts counts from its payment date")
  void paymentBeforeLeaseStart() {
    jdbc.update(
        "INSERT INTO lease (id, lease_number, lease_type, start_date, draft)"
            + " OVERRIDING SYSTEM VALUE VALUES (8129, 'V-A-NEXT', 'RESIDENTIAL', '2026-01-01', FALSE)");
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)"
            + " VALUES (8129, 8111, 1, '2026-01-01')");
    pay("2025-12-28", "300", null, 8129L);

    assertThat(ledger.balancesFor(PROPERTY, LocalDate.of(2025, 12, 27)))
        .extracting(LeaseBalance::leaseId)
        .containsExactly(LEASE);
    assertThat(ledger.balancesFor(PROPERTY, LocalDate.of(2025, 12, 28)))
        .filteredOn(b -> b.leaseId() == 8129)
        .extracting(LeaseBalance::paid, LeaseBalance::balance, LeaseBalance::arrears)
        .containsExactly(tuple(Money.of("300"), Money.of("300"), Money.ZERO));
    assertThat(ledger.incomeByMonth(PROPERTY, Year.of(2025)).get(11).received())
        .isEqualTo(Money.of("300"));
    assertThat(ledger.incomeByMonth(PROPERTY, Year.of(2026)))
        .allSatisfy(month -> assertThat(month.received()).isEqualTo(Money.ZERO));
  }

  @Test
  @DisplayName("F-62: unassigned payments per month")
  void unassignedPayments() {
    pay("2031-03-15", "99.90", null, null);
    pay("2031-03-20", "0.10", null, null);

    List<Money> unassigned = ledger.unassignedPaymentsByMonth(Year.of(2031));
    assertThat(unassigned).hasSize(12);
    assertThat(unassigned.get(2)).isEqualTo(Money.of("100"));
    assertThat(unassigned.get(3)).isEqualTo(Money.ZERO);
  }

  private void pay(String date, String amount, ChargeType designation) {
    pay(date, amount, designation, LEASE);
  }

  private void pay(String date, String amount, ChargeType designation, Long lease) {
    paymentService.record(
        new PaymentInput(
            LocalDate.parse(date), new BigDecimal(amount), null, null, lease, designation));
  }
}
