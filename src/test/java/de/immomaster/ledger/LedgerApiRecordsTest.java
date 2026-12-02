package de.immomaster.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LedgerApiRecordsTest {

  private static final DateRange Y2025 = DateRange.ofYear(2025);
  private static final YearMonth NOV = YearMonth.of(2025, 11);
  private static final YearMonth DEC = YearMonth.of(2025, 12);
  private static final LocalDate NOV_DUE = LocalDate.of(2025, 11, 5);
  private static final LocalDate DEC_DUE = LocalDate.of(2025, 12, 3);

  @Test
  @DisplayName("E-02: prepayment summary only for prepayment types; difference = paid - due")
  void prepaymentSummary() {
    assertThat(Arrays.stream(ChargeType.values()).filter(ChargeType::isPrepayment))
        .containsExactly(
            ChargeType.PREPAYMENT_OPERATING,
            ChargeType.PREPAYMENT_HEATING,
            ChargeType.PREPAYMENT_UTILITIES);

    PrepaymentSummary heating =
        new PrepaymentSummary(ChargeType.PREPAYMENT_HEATING, Money.of("1200"), Money.of("1050"));
    assertThat(heating.difference()).isEqualTo(Money.of("-150"));

    assertThatThrownBy(() -> new PrepaymentSummary(ChargeType.BASE_RENT, Money.ZERO, Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("E-02: VZ_IST is capped at VZ_SOLL, so a downward correction can't credit twice")
  void prepaymentPaidCappedAtDue() {
    assertThatThrownBy(() ->
            new PrepaymentSummary(ChargeType.PREPAYMENT_OPERATING, Money.of("80"), Money.of("100")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new PrepaymentSummary(ChargeType.PREPAYMENT_OPERATING, Money.of("80"), Money.of("-1")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(
            new PrepaymentSummary(ChargeType.PREPAYMENT_OPERATING, Money.of("80"), Money.of("80"))
                .difference())
        .isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-25/R-11: cost share 1,000 and VZ_IST 900 give balance -100, receivable 100")
  void settlementReceivableArithmetic() {
    Money vzIst = Money.of("900");
    Money costShare = Money.of("1000");
    Money balance = vzIst.minus(costShare); // R-11

    SettlementBooking booking =
        new SettlementBooking(14, 2025, 1, Y2025, balance, LocalDate.of(2026, 7, 31));
    assertThat(booking.isCredit()).isFalse();
    assertThat(booking.chargeAmount()).isEqualTo(Money.of("100"));
  }

  @Test
  @DisplayName("R-12/F-25: settlement booking needs a balance rounded to cents and real IDs")
  void settlementBookingValidation() {
    LocalDate due = LocalDate.of(2026, 7, 31);
    assertThatThrownBy(() -> new SettlementBooking(1, 7, 1, Y2025, Money.of("10.005"), due))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new SettlementBooking(1, 7, 1, Y2025, Money.of("10.5"), due).balance())
        .isEqualTo(Money.of("10.50"));
    assertThatThrownBy(() -> new SettlementBooking(0, 7, 1, Y2025, Money.ZERO, due))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SettlementBooking(1, 0, 1, Y2025, Money.ZERO, due))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-46/E-02: settlement booking needs a release number >= 1 and a closed period")
  void settlementBookingReleaseAndPeriod() {
    LocalDate due = LocalDate.of(2026, 7, 31);
    DateRange shortPeriod = DateRange.of(LocalDate.of(2025, 8, 15), LocalDate.of(2025, 12, 31));

    SettlementBooking reRelease = new SettlementBooking(1, 7, 2, shortPeriod, Money.ZERO, due);
    assertThat(reRelease.releaseNumber()).isEqualTo(2);
    assertThat(reRelease.period()).isEqualTo(shortPeriod);
    assertThatThrownBy(() -> new SettlementBooking(1, 7, 0, Y2025, Money.ZERO, due))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new SettlementBooking(
                1, 7, 1, DateRange.from(LocalDate.of(2025, 1, 1)), Money.ZERO, due))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new SettlementBooking(1, 7, 1, null, Money.ZERO, due))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("R-11/F-25: positive settlement balance is a credit, booked as negative charge")
  void settlementBookingSigns() {
    SettlementBooking credit =
        new SettlementBooking(1, 7, 1, Y2025, Money.of("84.10"), LocalDate.of(2026, 7, 31));
    assertThat(credit.isCredit()).isTrue();
    assertThat(credit.chargeAmount()).isEqualTo(Money.of("-84.10"));

    SettlementBooking amountDue =
        new SettlementBooking(1, 7, 2, Y2025, Money.of("-120.00"), LocalDate.of(2026, 7, 31));
    assertThat(amountDue.isCredit()).isFalse();
    assertThat(amountDue.chargeAmount()).isEqualTo(Money.of("120.00"));
  }

  @Test
  @DisplayName("R-14: a correction keeps its own due date, so it is not overdue since the month's")
  void correctionKeepsOwnDueDate() {
    LocalDate correctionDue = LocalDate.of(2026, 2, 10);
    Arrears arrears =
        new Arrears(
            3,
            LocalDate.of(2026, 2, 28),
            List.of(
                item(NOV, ChargeType.BASE_RENT, correctionDue, "25", "0"),
                item(NOV, ChargeType.BASE_RENT, NOV_DUE, "500", "450"),
                item(DEC, ChargeType.BASE_RENT, DEC_DUE, "500", "0")));

    assertThat(arrears.total()).isEqualTo(Money.of("575"));
    assertThat(arrears.oldestOpenDueDate()).contains(NOV_DUE);
    assertThat(arrears.items())
        .extracting(ArrearsItem::month, ArrearsItem::dueDate)
        .containsExactly(tuple(NOV, NOV_DUE), tuple(DEC, DEC_DUE), tuple(NOV, correctionDue));
  }

  @Test
  @DisplayName("R-14/T-21: arrears total, sorted items and oldest open due date")
  void arrearsOfTwoUnpaidMonths() {
    Arrears arrears =
        new Arrears(
            3,
            LocalDate.of(2025, 12, 31),
            List.of(
                item(DEC, ChargeType.BASE_RENT, DEC_DUE, "500", "0"),
                item(NOV, ChargeType.PREPAYMENT_OPERATING, NOV_DUE, "150", "0"),
                item(NOV, ChargeType.BASE_RENT, NOV_DUE, "500", "0"),
                item(DEC, ChargeType.PREPAYMENT_OPERATING, DEC_DUE, "150", "0")));

    assertThat(arrears.total()).isEqualTo(Money.of("1300"));
    assertThat(arrears.oldestOpenDueDate()).contains(NOV_DUE);
    assertThat(arrears.items())
        .extracting(ArrearsItem::dueDate, ArrearsItem::type)
        .containsExactly(
            tuple(NOV_DUE, ChargeType.BASE_RENT),
            tuple(NOV_DUE, ChargeType.PREPAYMENT_OPERATING),
            tuple(DEC_DUE, ChargeType.BASE_RENT),
            tuple(DEC_DUE, ChargeType.PREPAYMENT_OPERATING));
  }

  @Test
  @DisplayName("R-14/T-20: a partly paid charge counts with its open part only")
  void partialPayment() {
    ArrearsItem baseRent = item(NOV, ChargeType.BASE_RENT, NOV_DUE, "500", "450");
    assertThat(baseRent.open()).isEqualTo(Money.of("50"));

    Arrears arrears = new Arrears(3, LocalDate.of(2025, 11, 30), List.of(baseRent));
    assertThat(arrears.total()).isEqualTo(Money.of("50"));

    Arrears none = Arrears.none(3, LocalDate.of(2025, 11, 30));
    assertThat(none.isEmpty()).isTrue();
    assertThat(none.total()).isEqualTo(Money.ZERO);
    assertThat(none.oldestOpenDueDate()).isEmpty();
  }

  @Test
  @DisplayName("R-14: arrears reject paid or not yet due items")
  void arrearsRejectsInvalidItems() {
    LocalDate referenceDate = LocalDate.of(2025, 11, 30);
    assertThatThrownBy(() ->
            new Arrears(
                3, referenceDate, List.of(item(NOV, ChargeType.BASE_RENT, NOV_DUE, "500", "500"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new Arrears(
                3, referenceDate, List.of(item(DEC, ChargeType.BASE_RENT, DEC_DUE, "500", "0"))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-23: lease balance = paid - due; arrears never negative")
  void leaseBalance() {
    LocalDate referenceDate = LocalDate.of(2025, 12, 31);
    LeaseBalance balance =
        new LeaseBalance(3, referenceDate, Money.of("1300"), Money.of("1350"), Money.ZERO);
    assertThat(balance.balance()).isEqualTo(Money.of("50"));

    assertThatThrownBy(
            () -> new LeaseBalance(3, referenceDate, Money.ZERO, Money.ZERO, Money.of("-1")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-62: monthly income open part = due - paid; settlement results aren't rent")
  void monthlyIncome() {
    MonthlyIncome income =
        new MonthlyIncome(NOV, Money.of("4160"), Money.of("4160"), Money.of("3535"));
    assertThat(income.open()).isEqualTo(Money.of("625"));
    assertThat(ChargeType.SETTLEMENT_BALANCE.isRent()).isFalse();
    assertThat(ChargeType.ADDITIONAL_RENT.isRent()).isTrue();
  }

  private static ArrearsItem item(
      YearMonth month, ChargeType type, LocalDate dueDate, String due, String paid) {
    return new ArrearsItem(month, type, dueDate, Money.of(due), Money.of(paid));
  }
}
