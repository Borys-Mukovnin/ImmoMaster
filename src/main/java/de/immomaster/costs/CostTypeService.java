package de.immomaster.costs;

import java.util.List;
import java.util.Optional;

/**
 * The cost type catalog (F-30): the 17 types of § 2 BetrKV (seeded) plus custom types. Name and the
 * flags "umlagefähig" and "Heizkosten" can be maintained; the BetrKV number never changes and the
 * BetrKV types cannot be deleted. Cost types are not deleted in R1 at all, because cost items of
 * past years refer to them.
 */
public interface CostTypeService {

  /**
   * Returns all cost types: BetrKV types in catalog order, then custom types by name.
   *
   * @return the cost types
   */
  List<CostTypeSummary> findAll();

  /**
   * Returns one cost type.
   *
   * @param id the cost type
   * @return the cost type, or empty if it does not exist
   */
  Optional<CostTypeSummary> findById(long id);

  /**
   * Adds a custom cost type (without BetrKV number).
   *
   * @param name the name, required, unique regardless of case
   * @param allocatable whether its costs may be passed on to tenants
   * @param heating whether its costs are heating ancillary costs
   * @return the ID of the new cost type
   * @throws de.immomaster.common.error.BusinessException with a German message if the name is
   *     missing, too long or already used
   */
  long create(String name, boolean allocatable, boolean heating);

  /**
   * Changes name and flags of a cost type. Changing a flag changes how existing cost items are
   * settled, so it is rejected if a cost item of this type lies in a released settlement period
   * (BR-08), and settlement is notified for every affected property and year.
   *
   * @param id the cost type
   * @param name the name, required, unique regardless of case
   * @param allocatable whether its costs may be passed on to tenants
   * @param heating whether its costs are heating ancillary costs
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the cost type
   *     does not exist or the name is invalid
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if a flag changes and a
   *     cost item of this type is in a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     cost type in the meantime
   */
  void update(long id, String name, boolean allocatable, boolean heating, long expectedVersion);
}
