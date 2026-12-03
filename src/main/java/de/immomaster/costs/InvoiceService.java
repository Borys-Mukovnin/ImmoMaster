package de.immomaster.costs;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Maintains the invoices of cost items (Belege, F-32). The amount of a cost item is the sum of its
 * invoices; items without invoices or with 0-€ invoices have 0 €.
 *
 * <p>Invoices are assigned by service period (E-09): the settlement year is proposed from the end
 * of the service period and can be overridden. An invoice always belongs to the cost item of its
 * settlement year. If that year differs from the year of the cost item the clerk entered it for,
 * the invoice goes to the item with the same cost type and name in the settlement year of the same
 * property.
 *
 * <p>Every write is rejected if an affected settlement year is in a released or closed period
 * (BR-08, F-46), and every successful write publishes a {@link CostDataChangedEvent} for each
 * affected property and year.
 */
public interface InvoiceService {

  /**
   * Proposes the settlement year of an invoice from its service period (E-09): the year of the
   * period's last day. An invoice dated 12.01.2026 for winter service 2025 belongs to 2025.
   *
   * @param serviceTo the last day of the service period
   * @return the proposed settlement year
   */
  static int proposedSettlementYear(LocalDate serviceTo) {
    return serviceTo.getYear();
  }

  /**
   * Returns the invoices of a cost item, ordered by invoice date.
   *
   * @param costItemId the cost item
   * @return the invoices; empty if there are none or the item does not exist
   */
  List<InvoiceDetails> findByCostItem(long costItemId);

  /**
   * Returns one invoice for editing.
   *
   * @param id the invoice
   * @return the invoice, or empty if it does not exist
   */
  Optional<InvoiceDetails> findById(long id);

  /**
   * Adds an invoice. It is stored at the cost item of its settlement year (see class comment).
   *
   * @param costItemId the cost item the clerk entered the invoice for
   * @param data the invoice's fields
   * @return the ID of the new invoice
   * @throws de.immomaster.common.error.BusinessException with a German message if a field is
   *     invalid (e.g. a negative amount, BR-09), the cost item does not exist, or the settlement
   *     year has no matching cost item
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the settlement year is
   *     in a released or closed period
   */
  long create(long costItemId, InvoiceData data);

  /**
   * Changes an invoice. A changed settlement year moves it to the matching cost item of that year;
   * without a settlement year in {@code data} the invoice keeps its current year.
   *
   * @param id the invoice
   * @param data the new fields
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the invoice does
   *     not exist or a field is invalid (as for {@link #create})
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the old or the new
   *     settlement year is locked
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     invoice in the meantime
   */
  void update(long id, InvoiceData data, long expectedVersion);

  /**
   * Deletes an invoice.
   *
   * @param id the invoice
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the invoice does
   *     not exist
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if its settlement year is
   *     locked
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     invoice in the meantime
   */
  void delete(long id, long expectedVersion);
}
