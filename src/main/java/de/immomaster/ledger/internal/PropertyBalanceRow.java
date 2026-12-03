package de.immomaster.ledger.internal;

import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.LeaseBalance;
import java.util.List;

/**
 * One lease in the balances of a property (F-23).
 *
 * @param lease the lease
 * @param partyNames its parties on the reference date (the last ones if it ended before)
 * @param unitCodes its units on the reference date (the last ones if it ended before)
 * @param balance due, paid and arrears at the reference date (R-14)
 */
public record PropertyBalanceRow(
    LeaseSummary lease, List<String> partyNames, List<String> unitCodes, LeaseBalance balance) {

  public PropertyBalanceRow {
    partyNames = List.copyOf(partyNames);
    unitCodes = List.copyOf(unitCodes);
  }
}
