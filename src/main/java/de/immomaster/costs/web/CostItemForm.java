package de.immomaster.costs.web;

import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemDetails;
import java.math.BigDecimal;
import org.springframework.validation.BindingResult;

/**
 * Form-backing object for adding and editing a cost item (F-31). The fields are kept as entered;
 * {@link #toData} parses the allocation factor, everything else is checked by the service.
 */
public class CostItemForm {

  private Long costTypeId;
  private Long allocationKeyId;
  private String name;
  private String costGroup;
  private String contractor;
  private String reference;
  private String allocationFactor =
      GermanNumbers.decimal(CostItemDetails.DEFAULT_ALLOCATION_FACTOR);
  private Long version;

  /**
   * Fills a form with the fields of an existing item.
   *
   * @param item the item
   * @return the form
   */
  static CostItemForm of(CostItemDetails item) {
    CostItemData data = item.data();
    CostItemForm form = new CostItemForm();
    form.costTypeId = data.costTypeId();
    form.allocationKeyId = data.allocationKeyId();
    form.name = data.name();
    form.costGroup = data.costGroup();
    form.contractor = data.contractor();
    form.reference = data.reference();
    form.allocationFactor = GermanNumbers.decimal(data.allocationFactor());
    form.version = item.version();
    return form;
  }

  /**
   * Returns the entered fields for the service, or null if the allocation factor cannot be read. In
   * that case a German field error is added to {@code binding}.
   *
   * @param binding the binding result of this form
   * @return the data, or null
   */
  CostItemData toData(BindingResult binding) {
    BigDecimal factor = null;
    if (allocationFactor != null && !allocationFactor.isBlank()) {
      factor = GermanNumbers.parse(allocationFactor);
      if (factor == null) {
        binding.rejectValue(
            "allocationFactor", "invalid", "Bitte den Umlagefaktor als Zahl angeben, z. B. 1,0.");
        return null;
      }
    }
    return new CostItemData(
        costTypeId, allocationKeyId, name, costGroup, contractor, reference, factor);
  }

  public Long getCostTypeId() {
    return costTypeId;
  }

  public void setCostTypeId(Long costTypeId) {
    this.costTypeId = costTypeId;
  }

  public Long getAllocationKeyId() {
    return allocationKeyId;
  }

  public void setAllocationKeyId(Long allocationKeyId) {
    this.allocationKeyId = allocationKeyId;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public String getCostGroup() {
    return costGroup;
  }

  public void setCostGroup(String costGroup) {
    this.costGroup = costGroup;
  }

  public String getContractor() {
    return contractor;
  }

  public void setContractor(String contractor) {
    this.contractor = contractor;
  }

  public String getReference() {
    return reference;
  }

  public void setReference(String reference) {
    this.reference = reference;
  }

  public String getAllocationFactor() {
    return allocationFactor;
  }

  public void setAllocationFactor(String allocationFactor) {
    this.allocationFactor = allocationFactor;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }
}
