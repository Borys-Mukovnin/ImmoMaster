package de.immomaster.lease;

import java.util.Objects;

/**
 * A stored draft lease, loaded for editing (F-10, „Entwurf speichern“).
 *
 * @param lease the draft with its number
 * @param version the version to send with the next save (F-85)
 * @param data the fields as stored
 */
public record LeaseDraft(LeaseSummary lease, long version, LeaseData data) {

  public LeaseDraft {
    Objects.requireNonNull(lease, "lease");
    Objects.requireNonNull(data, "data");
  }
}
