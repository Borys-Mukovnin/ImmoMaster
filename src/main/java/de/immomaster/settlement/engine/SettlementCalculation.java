package de.immomaster.settlement.engine;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The complete output of the engine for one settlement period (F-42, F-43): usage segments and key
 * units, the allocated cost lines with control totals, every party's settlement and the totals.
 * Holds everything the result overview (figure 6) and the letters (F-45) need.
 *
 * @param result usage segments and key units (R-02 … R-05)
 * @param allocation the allocated cost lines and problems (R-06, R-07, R-09, R-13)
 * @param parties the settlement of every party, ordered by lease ID
 * @param totals the totals of the period
 */
public record SettlementCalculation(
    SettlementResult result,
    CostAllocation allocation,
    List<PartySettlementResult> parties,
    SettlementTotals totals) {

  /** Checks for nulls and copies the list. */
  public SettlementCalculation {
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(allocation, "allocation");
    parties = List.copyOf(Objects.requireNonNull(parties, "parties"));
    Objects.requireNonNull(totals, "totals");
  }

  /**
   * Returns the settlement of one party.
   *
   * @param leaseId the lease
   * @return its settlement, or empty if the lease is not part of the period
   */
  public Optional<PartySettlementResult> party(long leaseId) {
    return parties.stream().filter(p -> p.leaseId() == leaseId).findFirst();
  }

  /**
   * Whether the period may be released as far as the engine is concerned: all costs allocated and
   * all control totals met (R-13).
   *
   * @return true if the allocation has no problems
   */
  public boolean releaseAllowed() {
    return allocation.releaseAllowed();
  }
}
