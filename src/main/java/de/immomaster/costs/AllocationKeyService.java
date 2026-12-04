package de.immomaster.costs;

import java.util.List;
import java.util.Optional;

/**
 * The allocation keys (R-03) and their texts for the settlement letter (E-19: "alle Texte sind
 * pflegbar"). The keys are seeded; code and allocation method are fixed, and keys are neither added
 * nor deleted here. Only name and description can be changed, by ADMIN.
 */
public interface AllocationKeyService {

  /**
   * Returns all allocation keys ordered by code.
   *
   * @return the keys
   */
  List<AllocationKeySummary> findAll();

  /**
   * Returns one allocation key.
   *
   * @param id the allocation key
   * @return the key, or empty if it does not exist
   */
  Optional<AllocationKeySummary> findById(long id);

  /**
   * Returns the allocation key with a code, e.g. to explain the key of a cost item ({@link
   * CostItemSummary#allocationKeyCode()}) in the letter.
   *
   * @param code the code, e.g. {@code "MSE"}
   * @return the key, or empty if there is none with this code
   */
  Optional<AllocationKeySummary> findByCode(String code);

  /**
   * Changes name and description of an allocation key (E-19). Code and method stay unchanged.
   *
   * @param id the allocation key
   * @param name the name, required, at most 200 characters
   * @param description the description, at most 1000 characters; blank means none
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the key does not
   *     exist or a text is invalid
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     key in the meantime
   */
  void update(long id, String name, String description, long expectedVersion);
}
