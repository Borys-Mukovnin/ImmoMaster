package de.immomaster.costs;

import java.util.Objects;

/**
 * A cost type (Kostenart, F-30) for display and selection.
 *
 * @param id the cost type ID
 * @param betrkvNumber the number in § 2 BetrKV (1–17), or null for a custom cost type
 * @param name the name
 * @param allocatable whether costs of this type may be passed on to tenants ("umlagefähig")
 * @param heating whether costs of this type are heating ancillary costs ("Heizkosten", F-34)
 * @param version the optimistic-lock version, to send back when editing (F-85)
 */
public record CostTypeSummary(
    long id,
    Integer betrkvNumber,
    String name,
    boolean allocatable,
    boolean heating,
    long version) {

  /** Validates the record. */
  public CostTypeSummary {
    Objects.requireNonNull(name, "name");
  }

  /**
   * Returns whether this is one of the 17 types of § 2 BetrKV (cannot be deleted, number fixed).
   *
   * @return true for BetrKV types
   */
  public boolean isBetrkv() {
    return betrkvNumber != null;
  }
}
