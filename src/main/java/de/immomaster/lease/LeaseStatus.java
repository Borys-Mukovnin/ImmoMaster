package de.immomaster.lease;

/**
 * Status of a lease at a reference date (Vertragsstatus, spec 2.3.3). Derived from the data, never
 * stored or set by hand.
 */
public enum LeaseStatus {
  /** Saved in the wizard but not completed (Entwurf); creates no charges. */
  DRAFT,
  /** Completed, but the lease starts after the reference date (zukünftig). */
  FUTURE,
  /** Running and not terminated by the reference date (aktiv). */
  ACTIVE,
  /**
   * The termination was received on or before the reference date and the lease ends on or after it
   * (gekündigt).
   */
  TERMINATED,
  /** The lease ended before the reference date (beendet). */
  ENDED,
  /** The personal data of the lease was deleted after the retention period (anonymisiert, F-82). */
  ANONYMIZED
}
