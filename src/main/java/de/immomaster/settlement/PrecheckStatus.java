package de.immomaster.settlement;

/** Status of a pre-check item (Vorprüfung, F-41). */
public enum PrecheckStatus {
  /** Nothing to do. */
  OK,
  /** Must be confirmed by the user before the calculation (e.g. a cost item with 0 €). */
  WARNING,
  /** Blocks the calculation until the data is corrected. */
  ERROR
}
