package de.immomaster.costs;

import java.math.BigDecimal;

/**
 * A cost item for editing (F-31): its fields, whether it is ended for its year, and the version the
 * user starts from (F-85). For calculation, settlement uses {@link CostItemSummary}.
 *
 * @param id the cost item
 * @param propertyId the property
 * @param year the settlement year
 * @param data the editable fields; the allocation factor is never null here
 * @param ended whether the item is ended: settled in its year, not copied into the next year
 * @param hasInvoices whether the item has invoices; such items can be ended but not deleted
 * @param version the version for optimistic locking
 */
public record CostItemDetails(
    long id,
    long propertyId,
    int year,
    CostItemData data,
    boolean ended,
    boolean hasInvoices,
    long version) {

  /** The allocation factor for items without one. */
  public static final BigDecimal DEFAULT_ALLOCATION_FACTOR = BigDecimal.ONE;
}
