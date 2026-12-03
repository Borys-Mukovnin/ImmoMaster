package de.immomaster.settlement;

import java.util.List;
import java.util.Objects;

/**
 * Outcome of a calculation run (F-42, UC-10 step 4).
 *
 * @param period the period after the run, status CALCULATED
 * @param partyCount how many party settlements were stored
 * @param problems German messages of everything that blocks the release, e.g. a violated control
 *     total (R-13, UC-10 4b); empty if the period can be released
 */
public record SettlementRunResult(
    SettlementPeriodSummary period, int partyCount, List<String> problems) {

  /** Checks for nulls and copies the list. */
  public SettlementRunResult {
    Objects.requireNonNull(period, "period");
    problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
  }
}
