package de.immomaster.reporting;

/** Level of an alert (E-23), shown as Hinweis, Warnung or kritisch. */
public enum AlertLevel {
  INFO("Hinweis"),
  WARNING("Warnung"),
  CRITICAL("kritisch");

  private final String label;

  AlertLevel(String label) {
    this.label = label;
  }

  /**
   * Returns the German label shown in the UI.
   *
   * @return "Hinweis", "Warnung" or "kritisch"
   */
  public String label() {
    return label;
  }
}
