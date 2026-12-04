package de.immomaster.costs;

import java.util.Objects;

/**
 * An allocation key (Umlageschlüssel, R-03) with the texts shown in the settlement letter (E-19).
 *
 * @param id the allocation key ID
 * @param code the fixed code, e.g. {@code "MSE"}
 * @param name the neutral name for the letter, e.g. "Mischschlüssel Fläche/Personen"
 * @param allocationMethod how the key units are calculated (R-03), fixed
 * @param description the explanation of the key for the letter, may be null
 * @param version the optimistic-lock version, to send back when editing (F-85)
 */
public record AllocationKeySummary(
    long id,
    String code,
    String name,
    AllocationMethod allocationMethod,
    String description,
    long version) {

  /** Validates the record. */
  public AllocationKeySummary {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(allocationMethod, "allocationMethod");
  }
}
