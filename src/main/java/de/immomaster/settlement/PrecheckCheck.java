package de.immomaster.settlement;

/**
 * The checks of the pre-check checklist (Vorprüfung, F-41), in the order they are shown. Each check
 * yields one OK item or one item per problem it finds.
 */
public enum PrecheckCheck {
  /** Every allocatable cost item has a key the engine can calculate (FEST is not defined yet). */
  ALLOCATION_KEYS("Umlageschlüssel"),
  /** Every cost item has invoices; items with 0 € must be confirmed. */
  INVOICES("Belege"),
  /** The leases give consistent usage segments (one condition period per day, shares ≤ 1). */
  USAGE_DATA("Belegung"),
  /** Every user (lease unit or vacant unit) has a value for each WVZ key in use. */
  CONSUMPTION_READINGS("Verbrauchswerte (WVZ)"),
  /** The fuel stock at the end of the period is recorded. */
  FUEL_STOCK("Stichtagsbestand Brennstoff"),
  /** The heating costs can be split into base and consumption costs (R-07). */
  HEATING_COSTS("Heizkosten"),
  /** A degree-day table is valid for every year of the period. */
  DEGREE_DAYS("Gradtagtabelle"),
  /** No key has total units 0 while an amount is to be allocated by it (R-06). */
  TOTAL_UNITS("Gesamteinheiten je Schlüssel");

  private final String label;

  PrecheckCheck(String label) {
    this.label = label;
  }

  /**
   * Returns the German name of the check for the checklist.
   *
   * @return the label
   */
  public String label() {
    return label;
  }
}
