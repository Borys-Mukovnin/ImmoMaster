package de.immomaster.reporting.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.reporting.AlertLevel;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The arrears levels of E-23 for one lease: Hinweis, Warnung, kritisch (§ 543 Abs. 2 Nr. 3 BGB).
 * The rules and why they are read this way: decision {@code
 * docs/decisions/2026-12-02-reporting-arrears-levels.md}.
 *
 * @param noticeDays a lease is listed once the oldest overdue charge is more than this many days
 *     past its due date ({@code reporting.arrears-notice-days})
 * @param warningMonthlyRents Warnung from this many monthly rents ({@code
 *     reporting.arrears-warning-monthly-rents})
 */
record ArrearsLevels(int noticeDays, BigDecimal warningMonthlyRents) {

  ArrearsLevels {
    if (noticeDays < 0) {
      throw new IllegalArgumentException("noticeDays must not be negative, was " + noticeDays);
    }
    Objects.requireNonNull(warningMonthlyRents, "warningMonthlyRents");
    if (warningMonthlyRents.signum() <= 0) {
      throw new IllegalArgumentException(
          "warningMonthlyRents must be positive, was " + warningMonthlyRents);
    }
  }

  /**
   * Evaluates the arrears of one lease.
   *
   * @param arrears the open charges from the ledger at the reference date
   * @param monthlyRent the current gross rent (R-14); zero if unknown, then only Hinweis applies
   * @return empty if nothing is overdue yet or the grace period has not passed
   */
  Optional<Evaluation> evaluate(Arrears arrears, Money monthlyRent) {
    LocalDate referenceDate = arrears.referenceDate();
    // In Verzug from the day after the due date (§ 286 Abs. 2 Nr. 1 BGB).
    List<ArrearsItem> overdue =
        arrears.items().stream().filter(item -> item.dueDate().isBefore(referenceDate)).toList();
    if (overdue.isEmpty()) {
      return Optional.empty();
    }
    LocalDate oldestDueDate = overdue.getFirst().dueDate();
    if (!referenceDate.isAfter(oldestDueDate.plusDays(noticeDays))) {
      return Optional.empty();
    }
    Money amount = Money.sum(overdue.stream().map(ArrearsItem::open).toList());
    TreeMap<YearMonth, Money> openRentByMonth = openRentByMonth(overdue);
    AlertLevel level = AlertLevel.INFO;
    if (monthlyRent.isPositive()) {
      if (isTerminationGround(openRentByMonth, monthlyRent)) {
        level = AlertLevel.CRITICAL;
      } else if (amount.compareTo(monthlyRent.times(warningMonthlyRents)) >= 0) {
        level = AlertLevel.WARNING;
      }
    }
    List<YearMonth> months = overdue.stream().map(ArrearsItem::month).distinct().sorted().toList();
    return Optional.of(
        new Evaluation(
            level,
            amount,
            oldestDueDate,
            monthlyRent,
            months,
            List.copyOf(openRentByMonth.keySet())));
  }

  /**
   * § 543 Abs. 2 Nr. 3 BGB: (a) two consecutive due dates with open rent of more than one monthly
   * rent together (§ 569 Abs. 3 Nr. 1 BGB), or (b) open rent in at least two months (so over more
   * than two due dates) of at least two monthly rents.
   */
  private static boolean isTerminationGround(
      TreeMap<YearMonth, Money> openRentByMonth, Money monthlyRent) {
    Money total = Money.sum(openRentByMonth.values());
    if (openRentByMonth.size() >= 2 && total.compareTo(monthlyRent.times(2)) >= 0) {
      return true;
    }
    for (Map.Entry<YearMonth, Money> month : openRentByMonth.entrySet()) {
      Money next = openRentByMonth.get(month.getKey().plusMonths(1));
      if (next != null && month.getValue().plus(next).isGreaterThan(monthlyRent)) {
        return true;
      }
    }
    return false;
  }

  /** Open rent (not settlement balances) per month it belongs to; only months with rent open. */
  private static TreeMap<YearMonth, Money> openRentByMonth(List<ArrearsItem> overdue) {
    TreeMap<YearMonth, Money> result = new TreeMap<>();
    for (ArrearsItem item : overdue) {
      if (item.type().isRent()) {
        result.merge(item.month(), item.open(), Money::plus);
      }
    }
    return result;
  }

  /**
   * The level of one lease and what led to it.
   *
   * @param level the highest matching level
   * @param amount sum of all overdue charges
   * @param oldestOpenDueDate due date of the oldest overdue charge
   * @param monthlyRent the gross rent the thresholds were measured against
   * @param months months with overdue charges of any type, ascending
   * @param rentMonths months with overdue rent, ascending
   */
  record Evaluation(
      AlertLevel level,
      Money amount,
      LocalDate oldestOpenDueDate,
      Money monthlyRent,
      List<YearMonth> months,
      List<YearMonth> rentMonths) {}
}
