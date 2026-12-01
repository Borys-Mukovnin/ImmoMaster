package de.immomaster.masterdata.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface PropertyRepository extends JpaRepository<Property, Long> {

  List<Property> findAllByOrderByNameAscIdAsc();

  List<Property> findByActiveTrueOrderByNameAscIdAsc();
}
