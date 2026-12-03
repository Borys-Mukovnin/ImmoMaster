package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A lease of the CSV import (F-83) breaks a rule. Names the field and, for a condition period, its
 * valid-from date, so the import can map the error to file, row and column. The message is German.
 */
public class LeaseImportException extends BusinessException {

  private final String leaseNumber;
  private final LeaseImportField field;
  private final LocalDate conditionValidFrom;

  /**
   * Creates the exception.
   *
   * @param leaseNumber the lease number of the imported lease, may be null if it is missing
   * @param field the field the rule refers to
   * @param conditionValidFrom the valid-from date of the condition period, or null for a field of
   *     the lease itself
   * @param message the German message
   * @param cause the rejected check, may be null
   */
  public LeaseImportException(
      String leaseNumber,
      LeaseImportField field,
      LocalDate conditionValidFrom,
      String message,
      Throwable cause) {
    super(message, cause);
    this.leaseNumber = leaseNumber;
    this.field = Objects.requireNonNull(field, "field");
    this.conditionValidFrom = conditionValidFrom;
  }

  /**
   * Returns the lease number of the imported lease.
   *
   * @return the number as given, may be null
   */
  public String leaseNumber() {
    return leaseNumber;
  }

  /**
   * Returns the field the rule refers to.
   *
   * @return the field
   */
  public LeaseImportField field() {
    return field;
  }

  /**
   * Returns the valid-from date of the affected condition period ({@code konditionen.csv}).
   *
   * @return the date, or null if the error is about the lease itself ({@code vertraege.csv})
   */
  public LocalDate conditionValidFrom() {
    return conditionValidFrom;
  }
}
