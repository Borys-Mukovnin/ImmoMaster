package de.immomaster.lease;

/**
 * Status of a rental unit at a reference date (Einheitenstatus, F-03, spec 2.3.3). Derived from the
 * leases and the unit's master data, never stored.
 */
public enum UnitStatus {
  /** At least one lease without an end date holds the unit. */
  RENTED,
  /** Every lease holding the unit has an end date on or after the reference date. */
  TERMINATED,
  /** No lease holds the unit (E-10) and it can be rented. */
  VACANT,
  /** Not held by a lease, and blocked by a unit block or outside its rentable from/until. */
  BLOCKED
}
