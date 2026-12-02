package de.immomaster.costs;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Maintenance of the degree-day table (Gradtagtabelle, F-37): 12 per-mille values per validity year
 * whose sum must be 1,000 (BR-07). A table applies from its validity year until the next newer
 * table. Degree days are the same for all properties.
 */
public interface DegreeDayService {

  /**
   * Returns the validity years that have a table.
   *
   * @return the years, oldest first
   */
  List<Integer> validFromYears();

  /**
   * Returns the table stored for exactly this validity year.
   *
   * @param validFromYear the validity year
   * @return the table, or empty if none is stored for that year
   */
  Optional<DegreeDayTable> table(int validFromYear);

  /**
   * Returns the table that applies to a year: the one with the latest validity year that is not
   * after the given year.
   *
   * @param year the settlement year
   * @return the table, or empty if no table is valid yet
   */
  Optional<DegreeDayTable> tableFor(int year);

  /**
   * Returns the version of the stored table of a validity year, for optimistic locking (F-85).
   *
   * @param validFromYear the validity year
   * @return the version, or empty if no table is stored for that year
   */
  Optional<Long> tableVersion(int validFromYear);

  /**
   * Creates or replaces the table of a validity year.
   *
   * @param validFromYear the first year the table applies to (2000–2100)
   * @param perMille the 12 monthly values, January first, each 0–1,000, sum exactly 1,000 (BR-07)
   * @param expectedVersion the version the user started from ({@link #tableVersion}), or null if
   *     the user creates a new validity year
   * @throws de.immomaster.common.error.BusinessException with a German message if the values break
   *     BR-07 or the year is out of range
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if a property has a
   *     released settlement period in a year the table applies to (BR-08)
   * @throws org.springframework.dao.OptimisticLockingFailureException if another user saved the
   *     table of this year in the meantime (F-85)
   */
  void saveTable(int validFromYear, List<BigDecimal> perMille, Long expectedVersion);
}
