package de.immomaster.settlement;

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
}
