package de.immomaster.costs;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * Degree-day table (Gradtagtabelle, F-37): 12 per-mille values, January to December, valid from a
 * year until a newer table exists. The values add up to 1,000 (BR-07).
 *
 * @param validFromYear first year the table applies to
 * @param perMille the 12 monthly values, index 0 = January
 */
public record DegreeDayTable(int validFromYear, List<BigDecimal> perMille) {

  /** Required sum of the 12 values (BR-07). */
  public static final BigDecimal TOTAL = BigDecimal.valueOf(1000);

  private static final int SCALE = 10;

  /**
   * Validates the table and copies the values.
   *
   * @throws IllegalArgumentException if there are not exactly 12 values, a value is outside 0–1,000
   *     or the sum is not 1,000 (BR-07)
   */
  public DegreeDayTable {
    Objects.requireNonNull(perMille, "perMille");
    if (perMille.size() != 12) {
      throw new IllegalArgumentException("degree-day table needs 12 values: " + perMille.size());
    }
    perMille = List.copyOf(perMille);
    BigDecimal sum = BigDecimal.ZERO;
    for (BigDecimal value : perMille) {
      if (value.signum() < 0 || value.compareTo(TOTAL) > 0) {
        throw new IllegalArgumentException("per-mille value must be 0–1000: " + value);
      }
      sum = sum.add(value);
    }
    if (sum.compareTo(TOTAL) != 0) {
      throw new IllegalArgumentException("degree-day values must sum to 1000, not " + sum);
    }
  }

  /**
   * Returns the value of a month.
   *
   * @param month 1 = January … 12 = December
   * @return the per-mille value
   */
  public BigDecimal forMonth(int month) {
    if (month < 1 || month > 12) {
      throw new IllegalArgumentException("month must be 1-12: " + month);
    }
    return perMille.get(month - 1);
  }

  /**
   * Degree days of a period per R-04: Σ over all months touched of value_m × used days_m / days of
   * month_m (February 28 or 29), correct within a month. This table is used for all months of the
   * period; for periods spanning years with different tables use {@link CostService#degreeDays}.
   *
   * @param period a closed period
   * @return the degree days in per mille, 10 decimal places
   * @throws IllegalStateException if the period is open-ended
   */
  public BigDecimal degreeDays(DateRange period) {
    BigDecimal total = BigDecimal.ZERO;
    for (DateRange part : period.splitByMonth()) {
      YearMonth month = YearMonth.from(part.start());
      total =
          total.add(
              forMonth(month.getMonthValue())
                  .multiply(BigDecimal.valueOf(part.days()))
                  .divide(BigDecimal.valueOf(month.lengthOfMonth()), SCALE, RoundingMode.HALF_UP));
    }
    return total;
  }
}
