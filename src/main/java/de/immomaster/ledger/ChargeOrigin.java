package de.immomaster.ledger;

/**
 * Where a charge comes from (Herkunft). MONTHLY charges are never changed after creation; lease
 * changes and settlement re-bookings add CORRECTION charges (decision
 * 2026-11-30-ledger-retroactive-corrections).
 */
public enum ChargeOrigin {
  MONTHLY,
  SETTLEMENT,
  CORRECTION
}
