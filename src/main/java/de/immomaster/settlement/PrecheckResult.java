package de.immomaster.settlement;

import de.immomaster.common.DateRange;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Result of the pre-check (Vorprüfung, F-41) of a property and settlement year: errors block the
 * calculation, warnings must be confirmed (UC-10 step 4, 4a).
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param period the settlement period checked
 * @param items the checklist, ordered by {@link PrecheckCheck}
 * @param confirmedWarnings the warning keys confirmed for the period; may contain keys of warnings
 *     that no longer occur
 */
public record PrecheckResult(
    long propertyId,
    int year,
    DateRange period,
    List<PrecheckItem> items,
    Set<String> confirmedWarnings) {

  /** Copies the collections. */
  public PrecheckResult {
    Objects.requireNonNull(period, "period");
    items = List.copyOf(items);
    confirmedWarnings = Set.copyOf(confirmedWarnings);
  }

  /**
   * Returns the errors.
   *
   * @return the items with status ERROR
   */
  public List<PrecheckItem> errors() {
    return withStatus(PrecheckStatus.ERROR);
  }

  /**
   * Returns the warnings, confirmed or not.
   *
   * @return the items with status WARNING
   */
  public List<PrecheckItem> warnings() {
    return withStatus(PrecheckStatus.WARNING);
  }

  /**
   * Returns the warnings the user still has to confirm.
   *
   * @return the warnings whose key is not confirmed
   */
  public List<PrecheckItem> unconfirmedWarnings() {
    return warnings().stream().filter(w -> !confirmedWarnings.contains(w.key())).toList();
  }

  /**
   * Returns whether the calculation may run: no error and every warning confirmed.
   *
   * @return true if the period can be calculated
   */
  public boolean canCalculate() {
    return errors().isEmpty() && unconfirmedWarnings().isEmpty();
  }

  private List<PrecheckItem> withStatus(PrecheckStatus status) {
    return items.stream().filter(i -> i.status() == status).toList();
  }
}
