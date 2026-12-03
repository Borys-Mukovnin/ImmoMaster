package de.immomaster.masterdata.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PropertyRepository extends JpaRepository<Property, Long> {

  List<Property> findAllByOrderByNameAscIdAsc();

  // lower() on both sides, like the unique index uq_property_code
  @Query("select p from Property p where lower(p.code) = lower(:code)")
  Optional<Property> findByCode(String code);

  List<Property> findByActiveTrueOrderByNameAscIdAsc();
}
