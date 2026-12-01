package de.immomaster.costs;

/**
 * How the key units of an allocation key are calculated (Berechnungsart, R-03). The abbreviations
 * are kept as in the spec and the Excel solution.
 */
public enum AllocationMethod {
  /** Nutzfläche: living area × share × days. */
  NHN,
  /** Mischschlüssel: (round up(area / 15) + persons) × days. */
  MSE,
  /** Personentage: persons × days. */
  PNZ,
  /** Wohneinheiten: share × days, apartments only. */
  AWE,
  /** Gradtage: living area × share × degree days of the period (R-04). */
  AGT,
  /** Wärmezähler: recorded consumption value (F-36). */
  WVZ,
  /** Fester Betrag / fixed split. */
  FEST
}
