package de.immomaster.admin.internal.deletion;

/** Status of a {@link DeletionRun}; the values match the check constraint of the table. */
public enum DeletionRunStatus {
  /** Waits for the administrator. There is at most one such run. */
  PROPOSED,
  CONFIRMED,
  EXECUTED,
  /** Discarded by the administrator, or by the system because nobody is due any more. */
  CANCELLED
}
