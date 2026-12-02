package de.immomaster.settlement;

/**
 * Status of a settlement period (spec 2.3.3, F-40): OFFEN → BERECHNET → FREIGEGEBEN →
 * ABGESCHLOSSEN.
 */
public enum SettlementStatus {
  /** Data may still change; no valid calculation. */
  OPEN,
  /** Calculated; any change to the input data resets it to OPEN. */
  CALCULATED,
  /** Released: period locked (F-46), results booked into the ledger (F-25). */
  RELEASED,
  /** Letters created and sent. */
  CLOSED;

  /**
   * Returns whether changes with effect in the period are locked (BR-08, F-46).
   *
   * @return true for RELEASED and CLOSED
   */
  public boolean isLocked() {
    return this == RELEASED || this == CLOSED;
  }
}
