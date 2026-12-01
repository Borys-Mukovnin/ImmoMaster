package de.immomaster.masterdata.internal;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockSummary;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class RentalUnitServiceImpl implements RentalUnitService {

  private final RentalUnitRepository units;
  private final UnitBlockRepository blocks;

  RentalUnitServiceImpl(RentalUnitRepository units, UnitBlockRepository blocks) {
    this.units = units;
    this.blocks = blocks;
  }

  @Override
  public Optional<RentalUnitSummary> findById(long rentalUnitId) {
    return units.findById(rentalUnitId).map(unit -> withBlocks(List.of(unit)).getFirst());
  }

  @Override
  public List<RentalUnitSummary> findByIds(Collection<Long> rentalUnitIds) {
    if (rentalUnitIds.isEmpty()) {
      return List.of();
    }
    return withBlocks(units.findByIdInOrderByPropertyIdAscCodeAsc(rentalUnitIds));
  }

  @Override
  public List<RentalUnitSummary> findByProperty(long propertyId) {
    return withBlocks(units.findByPropertyIdOrderByCodeAsc(propertyId));
  }

  /** Loads the blocks of all given units with one query instead of one per unit. */
  private List<RentalUnitSummary> withBlocks(List<RentalUnit> found) {
    if (found.isEmpty()) {
      return List.of();
    }
    List<Long> ids = found.stream().map(RentalUnit::getId).toList();
    Map<Long, List<UnitBlockSummary>> blocksByUnit =
        blocks.findByRentalUnitIdInOrderByValidFromAsc(ids).stream()
            .collect(
                groupingBy(UnitBlock::getRentalUnitId, mapping(UnitBlock::toSummary, toList())));
    return found.stream()
        .map(unit -> unit.toSummary(blocksByUnit.getOrDefault(unit.getId(), List.of())))
        .toList();
  }
}
