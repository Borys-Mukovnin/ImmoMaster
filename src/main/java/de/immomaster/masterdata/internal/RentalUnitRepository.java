package de.immomaster.masterdata.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface RentalUnitRepository extends JpaRepository<RentalUnit, Long> {

  List<RentalUnit> findByIdInOrderByPropertyIdAscCodeAsc(Collection<Long> ids);

  List<RentalUnit> findByPropertyIdOrderByCodeAsc(Long propertyId);
}
