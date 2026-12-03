package de.immomaster.costs.internal;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Selection lists for the cost item pages (F-31): properties and allocation keys. */
@Service
@Transactional(readOnly = true)
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
public class CostItemPageOptions {

  private final PropertyService properties;
  private final AllocationKeyRepository allocationKeys;

  CostItemPageOptions(PropertyService properties, AllocationKeyRepository allocationKeys) {
    this.properties = properties;
    this.allocationKeys = allocationKeys;
  }

  /**
   * Returns all properties, deactivated ones included, because their past years stay viewable.
   *
   * @return the properties ordered by name
   */
  public List<PropertySummary> properties() {
    return properties.findAll();
  }

  /**
   * Returns the allocation keys for the selection on a cost item (R-03).
   *
   * @return the keys ordered by code
   */
  public List<AllocationKeyOption> allocationKeys() {
    return allocationKeys.findAllByOrderByCodeAsc().stream()
        .map(key -> new AllocationKeyOption(key.getId(), key.getCode(), key.getName()))
        .toList();
  }

  /**
   * An allocation key in a selection list.
   *
   * @param id the key
   * @param code the code, e.g. "NHN"
   * @param name the name, e.g. "Wohnfläche"
   */
  public record AllocationKeyOption(long id, String code, String name) {

    /**
     * Returns the text shown in the selection list.
     *
     * @return code and name, e.g. "NHN – Wohnfläche"
     */
    public String label() {
      return code + " – " + name;
    }
  }
}
