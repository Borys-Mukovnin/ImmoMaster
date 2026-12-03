package de.immomaster.masterdata;

/**
 * Allocation key for the base part of the heating costs of a property (Grundkostenschlüssel, E-06).
 * Stored by name in {@code property.base_cost_allocation_key}.
 *
 * <p>The names equal those of the allocation methods in costs, which masterdata must not depend on.
 */
public enum BaseCostAllocationKey {
  /** By degree days (anteilig nach Gradtagen), the default. */
  AGT,
  /** By usable area (Nutzfläche). */
  NHN
}
