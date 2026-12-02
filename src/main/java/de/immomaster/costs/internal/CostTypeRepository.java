package de.immomaster.costs.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Cost types (F-30). */
public interface CostTypeRepository extends JpaRepository<CostType, Long> {

  /** All cost types, BetrKV types first in catalog order, then custom types by name. */
  List<CostType> findAllByOrderByBetrkvNumberAscNameAsc();

  /** The seeded type with this § 2 BetrKV number. */
  Optional<CostType> findByBetrkvNumber(int betrkvNumber);

  /** Whether a cost type with this name exists, ignoring case (names are unique, F-30). */
  boolean existsByNameIgnoreCase(String name);

  /** Whether another cost type than {@code id} has this name, ignoring case. */
  boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);
}
