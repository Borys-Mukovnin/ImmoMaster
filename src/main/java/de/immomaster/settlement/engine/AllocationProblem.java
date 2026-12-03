package de.immomaster.settlement.engine;

import java.util.Objects;

/**
 * A reason why the costs cannot be allocated completely; it blocks the pre-check (F-41) and the
 * release (R-13). The message is German, for the clerk.
 *
 * @param type the kind of problem
 * @param costItemId the affected cost item, or null for heating/CO2 lines and control totals of
 *     those
 * @param keyCode the affected allocation key, or null
 * @param message the German message
 */
public record AllocationProblem(Type type, Long costItemId, String keyCode, String message) {

  /** Checks for nulls. */
  public AllocationProblem {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(message, "message");
  }

  /** The kinds of allocation problems. */
  public enum Type {
    /** G_k = 0 while the amount is &gt; 0 (R-06). */
    NO_TOTAL_UNITS,
    /** The key's units cannot be calculated, e.g. FEST or AGT without degree-day table. */
    KEY_NOT_AVAILABLE,
    /**
     * Heating or CO2 costs exist, but there is no heating cost split to allocate them by (R-07).
     */
    MISSING_HEATING_SPLIT,
    /** A control total is not met (R-13). */
    CONTROL_TOTAL
  }
}
