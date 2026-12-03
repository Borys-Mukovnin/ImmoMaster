package de.immomaster.lease;

import java.util.List;
import java.util.Objects;

/**
 * The outcome of saving a lease.
 *
 * @param lease the saved lease with its number and version
 * @param version the new version, for the next save of the same form (F-85)
 * @param warnings German hints the user should see, e.g. household size 0 (BR-09); never blocking
 */
public record LeaseSaveResult(LeaseSummary lease, long version, List<String> warnings) {

  public LeaseSaveResult {
    Objects.requireNonNull(lease, "lease");
    warnings = List.copyOf(warnings);
  }
}
