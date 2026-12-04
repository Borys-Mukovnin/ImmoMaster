package de.immomaster.admin.internal.parameter;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence for {@link SystemParameter}. */
interface SystemParameterRepository extends JpaRepository<SystemParameter, Long> {

  Optional<SystemParameter> findByKey(String key);

  List<SystemParameter> findAllByOrderByKeyAsc();
}
