package de.immomaster.lease;

/**
 * Deposit type (Kautionsart): cash, deposit account or guarantee (Barkaution, Kautionskonto,
 * Bürgschaft). Values match the check constraint of the baseline schema.
 */
public enum DepositType {
  CASH,
  DEPOSIT_ACCOUNT,
  GUARANTEE
}
