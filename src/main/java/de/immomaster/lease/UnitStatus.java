package de.immomaster.lease;

/**
 * Status of a rental unit at a reference date (Einheitenstatus, F-03, spec 2.3.3). Derived from the
 * leases and the unit's master data, never stored.
 */
public enum UnitStatus {
  /** Held by at least one lease that was not terminated by the reference date. */
  RENTED,
  /**
   * Every lease holding the unit was terminated: its termination was received on or before the
   * reference date and it ends on or after it (spec 2.3.3 GEKÜNDIGT). A fixed-term lease without a
   * termination counts as rented.
   */
  TERMINATED,
  /** No lease holds the unit (E-10) and it can be rented. */
  VACANT,
  /** Not held by a lease, and blocked by a unit block or outside its rentable from/until. */
  BLOCKED
}
