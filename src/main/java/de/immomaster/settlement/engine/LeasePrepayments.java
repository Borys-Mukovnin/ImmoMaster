package de.immomaster.settlement.engine;

import de.immomaster.ledger.PrepaymentSummary;
import java.util.List;
import java.util.Objects;

/**
 * The prepayments of a lease for the settlement period from the ledger (F-43).
 *
 * @param leaseId the lease
 * @param prepayments due and paid per prepayment type
 */
public record LeasePrepayments(long leaseId, List<PrepaymentSummary> prepayments) {

  /** Copies the list. */
  public LeasePrepayments {
    prepayments = List.copyOf(Objects.requireNonNull(prepayments, "prepayments"));
  }
}
