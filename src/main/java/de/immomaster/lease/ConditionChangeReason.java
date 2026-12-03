package de.immomaster.lease;

/** Reason of a condition change (Änderungsgrund, UC-05 step 3). */
public enum ConditionChangeReason {
  RENT_INCREASE("Mieterhöhung"),
  PREPAYMENT_ADJUSTMENT("Vorauszahlungsanpassung"),
  HOUSEHOLD_SIZE("Personenzahl"),
  ADDITIONAL_OBJECT("Zusatzobjekt"),
  OTHER("Sonstiges");

  private final String label;

  ConditionChangeReason(String label) {
    this.label = label;
  }

  /**
   * Returns the German label for the UI.
   *
   * @return e.g. „Mieterhöhung“
   */
  public String label() {
    return label;
  }
}
