package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.Money;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.ChargeType;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.internal.ArrearsLevels.Evaluation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArrearsLevelsTest {

  private static final ArrearsLevels LEVELS = new ArrearsLevels(5, BigDecimal.ONE);
  private static final Money RENT = Money.of("650.00");
  private static final YearMonth NOV = YearMonth.of(2025, 11);
  private static final YearMonth DEC = YearMonth.of(2025, 12);
  // 3rd working day of the month.
  private static final LocalDate NOV_DUE = LocalDate.of(2025, 11, 5);
  private static final LocalDate DEC_DUE = LocalDate.of(2025, 12, 3);

  @Test
  @DisplayName("T-21: 650 € gross rent, November unpaid → Warnung once 5 days past due")
  void t21Warning() {
    LocalDate referenceDate = NOV_DUE.plusDays(6);
    Arrears arrears = arrears(referenceDate, open(NOV, NOV_DUE, "650.00"));

    Evaluation result = LEVELS.evaluate(arrears, RENT).orElseThrow();

    assertThat(result.level()).isEqualTo(AlertLevel.WARNING);
    assertThat(result.amount()).isEqualTo(Money.of("650.00"));
    assertThat(result.oldestOpenDueDate()).isEqualTo(NOV_DUE);
  }

  @Test
  @DisplayName(
      "T-21: November and December unpaid → 1,300 € kritisch the day after December's due date")
  void t21Critical() {
    LocalDate referenceDate = DEC_DUE.plusDays(1);
    Arrears arrears =
        arrears(referenceDate, open(NOV, NOV_DUE, "650.00"), open(DEC, DEC_DUE, "650.00"));

    Evaluation result = LEVELS.evaluate(arrears, RENT).orElseThrow();

    assertThat(result.level()).isEqualTo(AlertLevel.CRITICAL);
    assertThat(result.amount()).isEqualTo(Money.of("1300.00"));
    assertThat(result.rentMonths()).containsExactly(NOV, DEC);
  }

  @Test
  @DisplayName("E-23: on December's due date itself only November counts (Warnung, not kritisch)")
  void itemDueOnReferenceDateIsNotOverdue() {
    Arrears arrears = arrears(DEC_DUE, open(NOV, NOV_DUE, "650.00"), open(DEC, DEC_DUE, "650.00"));

    Evaluation result = LEVELS.evaluate(arrears, RENT).orElseThrow();

    assertThat(result.level()).isEqualTo(AlertLevel.WARNING);
    assertThat(result.amount()).isEqualTo(Money.of("650.00"));
    assertThat(result.months()).containsExactly(NOV);
  }

  @Test
  @DisplayName("E-23: no entry until the due date + 5 days has passed")
  void gracePeriod() {
    assertThat(LEVELS.evaluate(arrears(NOV_DUE, open(NOV, NOV_DUE, "650.00")), RENT)).isEmpty();
    assertThat(LEVELS.evaluate(arrears(NOV_DUE.plusDays(5), open(NOV, NOV_DUE, "650.00")), RENT))
        .isEmpty();
    assertThat(LEVELS.evaluate(arrears(NOV_DUE.plusDays(6), open(NOV, NOV_DUE, "650.00")), RENT))
        .isPresent();
  }

  @Test
  @DisplayName("F-61: 30 € open → Hinweis (figure 7: Mieter15)")
  void smallAmountIsNotice() {
    Arrears arrears = arrears(NOV_DUE.plusDays(10), open(NOV, NOV_DUE, "30.00"));

    assertThat(LEVELS.evaluate(arrears, RENT)).map(Evaluation::level).contains(AlertLevel.INFO);
  }

  @Test
  @DisplayName("F-61: no open charges (paid or credit balance) → no entry")
  void noArrears() {
    assertThat(LEVELS.evaluate(Arrears.none(1, DEC_DUE.plusDays(10)), RENT)).isEmpty();
  }

  @Test
  @DisplayName("E-23: Warnung from exactly one monthly rent, Hinweis just below")
  void warningThreshold() {
    LocalDate referenceDate = NOV_DUE.plusDays(10);

    assertThat(level(arrears(referenceDate, open(NOV, NOV_DUE, "649.99")), RENT))
        .contains(AlertLevel.INFO);
    assertThat(level(arrears(referenceDate, open(NOV, NOV_DUE, "650.00")), RENT))
        .contains(AlertLevel.WARNING);
  }

  @Test
  @DisplayName("E-23: the Warnung threshold comes from the parameter (2 monthly rents)")
  void warningThresholdParameter() {
    ArrearsLevels twoRents = new ArrearsLevels(5, new BigDecimal("2"));
    Arrears arrears = arrears(NOV_DUE.plusDays(10), open(NOV, NOV_DUE, "650.00"));

    assertThat(twoRents.evaluate(arrears, RENT).map(Evaluation::level)).contains(AlertLevel.INFO);
  }

  @Test
  @DisplayName(
      "E-23: two consecutive due dates with exactly one monthly rent open together → not kritisch"
          + " (§ 569 Abs. 3 Nr. 1 BGB: more than one)")
  void consecutiveExactlyOneRent() {
    Arrears arrears =
        arrears(DEC_DUE.plusDays(1), open(NOV, NOV_DUE, "325.00"), open(DEC, DEC_DUE, "325.00"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.WARNING);
  }

  @Test
  @DisplayName("E-23: two consecutive due dates with more than one monthly rent open → kritisch")
  void consecutiveMoreThanOneRent() {
    Arrears arrears =
        arrears(DEC_DUE.plusDays(1), open(NOV, NOV_DUE, "325.00"), open(DEC, DEC_DUE, "325.01"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.CRITICAL);
  }

  @Test
  @DisplayName(
      "E-23: open rent over more than two due dates reaching two monthly rents → kritisch;"
          + " just below → Warnung")
  void spreadOverMoreThanTwoDueDates() {
    YearMonth jan = YearMonth.of(2026, 1);
    LocalDate janDue = LocalDate.of(2026, 1, 6);
    LocalDate referenceDate = janDue.plusDays(1);
    // November and January, not consecutive: only rule (b) can apply.
    assertThat(
            level(
                arrears(referenceDate, open(NOV, NOV_DUE, "650.00"), open(jan, janDue, "650.00")),
                RENT))
        .contains(AlertLevel.CRITICAL);
    assertThat(
            level(
                arrears(referenceDate, open(NOV, NOV_DUE, "650.00"), open(jan, janDue, "649.99")),
                RENT))
        .contains(AlertLevel.WARNING);
  }

  @Test
  @DisplayName(
      "E-23: a settlement back payment counts for Warnung but not for the termination ground")
  void settlementBalanceIsNotRent() {
    LocalDate referenceDate = DEC_DUE.plusDays(1);
    Arrears arrears =
        arrears(
            referenceDate,
            item(NOV, ChargeType.SETTLEMENT_BALANCE, NOV_DUE, "2000.00"),
            open(DEC, DEC_DUE, "100.00"));

    Evaluation result = LEVELS.evaluate(arrears, RENT).orElseThrow();

    assertThat(result.level()).isEqualTo(AlertLevel.WARNING);
    assertThat(result.amount()).isEqualTo(Money.of("2100.00"));
    assertThat(result.rentMonths()).containsExactly(DEC);
    assertThat(result.months()).containsExactly(NOV, DEC);
  }

  @Test
  @DisplayName("E-23: rent components of one month count together (base rent and prepayments)")
  void componentsOfOneMonthCountTogether() {
    LocalDate referenceDate = DEC_DUE.plusDays(1);
    Arrears arrears =
        arrears(
            referenceDate,
            item(NOV, ChargeType.PREPAYMENT_OPERATING, NOV_DUE, "150.00"),
            item(NOV, ChargeType.BASE_RENT, NOV_DUE, "500.00"),
            item(DEC, ChargeType.PREPAYMENT_OPERATING, DEC_DUE, "150.00"),
            item(DEC, ChargeType.BASE_RENT, DEC_DUE, "500.00"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.CRITICAL);
  }

  @Test
  @DisplayName(
      "E-23: two monthly rents open in a single month (rent lowered since) → not kritisch,"
          + " only one due date is in arrears")
  void twoRentsInOneMonthIsNotCritical() {
    Arrears arrears = arrears(NOV_DUE.plusDays(10), open(NOV, NOV_DUE, "1300.00"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.WARNING);
  }

  @Test
  @DisplayName("E-23: consecutive due dates across the turn of the year (December, January)")
  void consecutiveAcrossYearEnd() {
    YearMonth jan = YearMonth.of(2026, 1);
    LocalDate janDue = LocalDate.of(2026, 1, 6);
    Arrears arrears =
        arrears(janDue.plusDays(1), open(DEC, DEC_DUE, "400.00"), open(jan, janDue, "400.00"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.CRITICAL);
  }

  @Test
  @DisplayName("E-23: the highest matching level wins (Hinweis, Warnung and kritisch all match)")
  void highestLevelWins() {
    // Past the grace period (Hinweis), ≥ 1 rent (Warnung), two consecutive months > 1 rent.
    Arrears arrears =
        arrears(DEC_DUE.plusDays(6), open(NOV, NOV_DUE, "650.00"), open(DEC, DEC_DUE, "650.00"));

    assertThat(level(arrears, RENT)).contains(AlertLevel.CRITICAL);
  }

  @Test
  @DisplayName("E-23: without a known monthly rent only Hinweis applies")
  void unknownRentOnlyNotice() {
    Arrears arrears =
        arrears(DEC_DUE.plusDays(1), open(NOV, NOV_DUE, "650.00"), open(DEC, DEC_DUE, "650.00"));

    assertThat(level(arrears, Money.ZERO)).contains(AlertLevel.INFO);
  }

  @Test
  @DisplayName("E-23: thresholds must be sensible")
  void invalidThresholds() {
    assertThatThrownBy(() -> new ArrearsLevels(-1, BigDecimal.ONE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ArrearsLevels(5, BigDecimal.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Optional<AlertLevel> level(Arrears arrears, Money rent) {
    return LEVELS.evaluate(arrears, rent).map(Evaluation::level);
  }

  static Arrears arrears(LocalDate referenceDate, ArrearsItem... items) {
    return new Arrears(1, referenceDate, List.of(items));
  }

  static ArrearsItem open(YearMonth month, LocalDate dueDate, String amount) {
    return item(month, ChargeType.BASE_RENT, dueDate, amount);
  }

  static ArrearsItem item(YearMonth month, ChargeType type, LocalDate dueDate, String amount) {
    return new ArrearsItem(month, type, dueDate, Money.of(amount), Money.ZERO);
  }
}
