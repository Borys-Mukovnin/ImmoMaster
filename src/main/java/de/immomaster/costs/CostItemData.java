package de.immomaster.costs;

import java.math.BigDecimal;

/**
 * The editable fields of a cost item (Kostenposition, F-31), as entered by the clerk. Validation
 * happens in {@link CostItemService}, so a form can pass its values unchanged.
 *
 * @param costTypeId the cost type (F-30), required
 * @param allocationKeyId the allocation key (R-03), required
 * @param name the item's name, required, at most 200 characters
 * @param costGroup the cost group for the letter, optional, at most 100 characters
 * @param contractor the contractor, optional, at most 200 characters
 * @param reference the contract reference, optional, at most 100 characters
 * @param allocationFactor the allocation factor (R-06); null means the default 1.0
 */
public record CostItemData(
    Long costTypeId,
    Long allocationKeyId,
    String name,
    String costGroup,
    String contractor,
    String reference,
    BigDecimal allocationFactor) {}
