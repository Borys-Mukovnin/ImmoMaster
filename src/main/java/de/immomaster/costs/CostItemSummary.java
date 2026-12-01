package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A cost item of a property and settlement year (Kostenposition, F-31) with its amount (sum of its
 * invoices, F-32), as input for the settlement engine.
 *
 * @param id the cost item ID
 * @param propertyId the property
 * @param year the settlement year
 * @param costTypeId the cost type (F-30)
 * @param costTypeName the cost type's name, e.g. "Wasserversorgung"
 * @param betrkvNumber the number in § 2 BetrKV (1–17), or null for a custom cost type
 * @param allocatable whether the cost type may be passed on to tenants
 * @param heating whether the cost type counts as heating ancillary cost (F-34)
 * @param name the item's name
 * @param costGroup the cost group for the letter, may be null
 * @param contractor the contractor, may be null
 * @param reference the contract reference, may be null
 * @param allocationKeyCode the allocation key's code
 * @param allocationMethod how the allocation key's units are calculated (R-03)
 * @param allocationFactor the factor applied to the amount (default 1.0, &gt; 0)
 * @param amount the sum of the item's invoices, unrounded; 0 € for items without invoices
 */
public record CostItemSummary(
    long id,
    long propertyId,
    int year,
    long costTypeId,
    String costTypeName,
    Integer betrkvNumber,
    boolean allocatable,
    boolean heating,
    String name,
    String costGroup,
    String contractor,
    String reference,
    String allocationKeyCode,
    AllocationMethod allocationMethod,
    BigDecimal allocationFactor,
    Money amount) {

  /**
   * Validates the item.
   *
   * @throws NullPointerException if a required component is null
   * @throws IllegalArgumentException if the allocation factor is not positive
   */
  public CostItemSummary {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(allocationKeyCode, "allocationKeyCode");
    Objects.requireNonNull(allocationMethod, "allocationMethod");
    Objects.requireNonNull(allocationFactor, "allocationFactor");
    Objects.requireNonNull(amount, "amount");
    if (allocationFactor.signum() <= 0) {
      throw new IllegalArgumentException("allocationFactor must be > 0: " + allocationFactor);
    }
  }

  /**
   * Returns the amount to be allocated: sum of invoices × allocation factor (R-06), unrounded.
   *
   * @return the allocation amount
   */
  public Money allocationAmount() {
    return amount.times(allocationFactor);
  }
}
