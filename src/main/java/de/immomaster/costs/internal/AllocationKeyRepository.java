package de.immomaster.costs.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Allocation keys (R-03/R-05). */
public interface AllocationKeyRepository extends JpaRepository<AllocationKey, Long> {

  /** The key with this code, e.g. {@code "WVZ"}. */
  Optional<AllocationKey> findByCode(String code);

  /** All keys ordered by code, e.g. for a selection list. */
  List<AllocationKey> findAllByOrderByCodeAsc();
}
