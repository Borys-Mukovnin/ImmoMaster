package de.immomaster.masterdata.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface UnitBlockRepository extends JpaRepository<UnitBlock, Long> {

  List<UnitBlock> findByRentalUnitIdInOrderByValidFromAsc(Collection<Long> rentalUnitIds);
}
