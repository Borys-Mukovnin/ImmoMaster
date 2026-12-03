package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import java.util.List;
import java.util.Objects;

/**
 * The costs of a settlement period allocated to the parties and the vacancy (R-06, R-07, R-09) with
 * the control totals (R-13). Amounts are unrounded (R-12).
 *
 * @param lines the allocated lines: cost items first (in input order), then heating base and
 *     consumption, then CO2 base and consumption; lines that could not be allocated are missing and
 *     reported in {@code problems}
 * @param co2LandlordShare the landlord's part of the CO2 costs, reported separately (R-09); 0 € if
 *     there are none
 * @param problems everything that blocks the pre-check and the release; empty if allocation is
 *     complete
 */
public record CostAllocation(
    List<CostShareLine> lines, Money co2LandlordShare, List<AllocationProblem> problems) {

  /** Copies the lists. */
  public CostAllocation {
    lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
    Objects.requireNonNull(co2LandlordShare, "co2LandlordShare");
    problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
  }

  /**
   * Whether the settlement may be released as far as the cost allocation is concerned: every cost
   * was allocated and all control totals match (R-13).
   *
   * @return true if there are no problems
   */
  public boolean releaseAllowed() {
    return problems.isEmpty();
  }

  /**
   * The total cost share of a party over all lines, unrounded.
   *
   * @param leaseId the lease
   * @return Σ of its shares
   */
  public Money costShareOf(long leaseId) {
    return Money.sum(lines.stream().map(l -> l.shareOf(leaseId)).toList());
  }

  /**
   * The vacancy's total share over all lines (landlord's part), unrounded.
   *
   * @return Σ vacancy shares
   */
  public Money vacancyShare() {
    return Money.sum(lines.stream().map(CostShareLine::vacancyShare).toList());
  }
}
