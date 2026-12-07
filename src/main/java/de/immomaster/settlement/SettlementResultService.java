package de.immomaster.settlement;

import de.immomaster.costs.HeatingCostSplit;
import java.util.Optional;

/** The stored results of a settlement period (F-44): overview per property and per party. */
public interface SettlementResultService {

  /**
   * Returns the result overview of the current calculation of a period (UC-10 step 4, figure 6).
   * Released and closed periods keep the results of their release.
   *
   * @param periodId the period
   * @return the overview; empty if the period does not exist or is OPEN (not calculated)
   */
  Optional<SettlementOverview> overview(long periodId);

  /**
   * Returns the heating cost split (R-07) the current calculation of a period used, for the result
   * overview and the verification report (F-44, F-46). It stays the same after a change of the
   * property's heating settings or the heating costs. Periods calculated before the split was
   * stored read it from costs.
   *
   * @param periodId the period
   * @return the split; empty if the period does not exist, is OPEN or has no heating costs
   * @throws de.immomaster.common.error.BusinessException only for a period calculated before the
   *     split was stored, if costs can no longer calculate it (e.g. a missing stock reading)
   */
  Optional<HeatingCostSplit> heatingCostSplit(long periodId);

  /**
   * Logs in the audit log that the verification report of a period was exported (F-81: exports with
   * user and time). The entry is written after this method's transaction commits.
   *
   * @param periodId the period
   * @param actor login of the user who downloaded the report
   * @throws java.util.NoSuchElementException if the period does not exist
   */
  void recordReportExport(long periodId, String actor);
}
