package de.immomaster.masterdata.internal;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;

import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitDetails;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockData;
import de.immomaster.masterdata.UnitBlockSummary;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/** Rental unit lookups and maintenance (F-02). See {@link RentalUnitService} for the rules. */
@Service
@Validated
@Transactional(readOnly = true)
class RentalUnitServiceImpl implements RentalUnitService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final RentalUnitRepository units;
  private final UnitBlockRepository blocks;
  private final PropertyRepository properties;
  private final ApplicationEventPublisher events;

  RentalUnitServiceImpl(
      RentalUnitRepository units,
      UnitBlockRepository blocks,
      PropertyRepository properties,
      ApplicationEventPublisher events) {
    this.units = units;
    this.blocks = blocks;
    this.properties = properties;
    this.events = events;
  }

  @Override
  public Optional<RentalUnitSummary> findById(long rentalUnitId) {
    return units.findById(rentalUnitId).map(unit -> withBlocks(List.of(unit)).getFirst());
  }

  @Override
  public Optional<RentalUnitSummary> findByCode(long propertyId, String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    return units
        .findByCode(propertyId, code.strip())
        .map(unit -> withBlocks(List.of(unit)).getFirst());
  }

  @Override
  public Optional<RentalUnitDetails> findDetails(long rentalUnitId) {
    return units
        .findById(rentalUnitId)
        .map(unit ->
            unit.toDetails(blocksOf(rentalUnitId).stream().map(UnitBlock::toDetails).toList()));
  }

  @Override
  public List<RentalUnitSummary> findByIds(Collection<Long> rentalUnitIds) {
    if (rentalUnitIds.isEmpty()) {
      return List.of();
    }
    return withBlocks(units.findByIdInOrderByPropertyIdAscCodeAsc(rentalUnitIds));
  }

  @Override
  public List<RentalUnitSummary> searchByCode(String query, int limit) {
    if (query == null || query.isBlank() || limit <= 0) {
      return List.of();
    }
    String pattern = "%" + PersonServiceImpl.escapeLike(query.strip()) + "%";
    return withBlocks(units.searchByCode(pattern, Limit.of(Math.min(limit, MAX_SEARCH_RESULTS))));
  }

  @Override
  public List<RentalUnitSummary> findByProperty(long propertyId) {
    return withBlocks(units.findByPropertyIdOrderByCodeAsc(propertyId));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(long propertyId, RentalUnitData data) {
    if (!properties.existsById(propertyId)) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
    requireFreeCode(propertyId, data.code(), null);
    RentalUnit unit = new RentalUnit(propertyId, data);
    save(unit, data.code());
    publishChange(unit);
    return unit.getId();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(long rentalUnitId, RentalUnitData data, long expectedVersion) {
    RentalUnit unit = load(rentalUnitId);
    requireVersion(unit, expectedVersion);
    requireFreeCode(unit.getPropertyId(), data.code(), rentalUnitId);
    unit.apply(data);
    save(unit, data.code());
    publishChange(unit);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void delete(long rentalUnitId, long expectedVersion) {
    RentalUnit unit = load(rentalUnitId);
    requireVersion(unit, expectedVersion);
    try {
      blocks.deleteAll(blocksOf(rentalUnitId));
      blocks.flush();
      units.delete(unit);
      units.flush();
    } catch (DataIntegrityViolationException e) {
      // Leases and consumption values reference the unit. Both belong to higher modules, so their
      // foreign keys answer the question instead of a call.
      throw new BusinessException(
          "Die Mieteinheit hat noch Mietverträge oder Verbrauchswerte und kann nicht gelöscht"
              + " werden. Bitte tragen Sie stattdessen ein Datum bei „vermietbar bis“ ein.",
          e);
    }
    publishChange(unit);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long addBlock(long rentalUnitId, UnitBlockData data) {
    RentalUnit unit = load(rentalUnitId);
    UnitBlock block = blocks.save(new UnitBlock(rentalUnitId, data));
    publishChange(unit);
    return block.getId();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void updateBlock(long blockId, UnitBlockData data, long expectedVersion) {
    UnitBlock block = loadBlock(blockId, expectedVersion);
    block.apply(data);
    blocks.saveAndFlush(block);
    publishChange(load(block.getRentalUnitId()));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void removeBlock(long blockId, long expectedVersion) {
    UnitBlock block = loadBlock(blockId, expectedVersion);
    blocks.delete(block);
    blocks.flush();
    publishChange(load(block.getRentalUnitId()));
  }

  private RentalUnit load(long rentalUnitId) {
    return units
        .findById(rentalUnitId)
        .orElseThrow(() -> new BusinessException("Die Mieteinheit wurde nicht gefunden."));
  }

  private UnitBlock loadBlock(long blockId, long expectedVersion) {
    UnitBlock block =
        blocks
            .findById(blockId)
            .orElseThrow(() -> new BusinessException("Die Sperre wurde nicht gefunden."));
    requireVersion(block, expectedVersion);
    return block;
  }

  private static void requireVersion(MasterdataEntity entity, long expectedVersion) {
    if (entity.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          entity.getClass().getSimpleName() + " " + entity.getId() + " was changed meanwhile");
    }
  }

  private void requireFreeCode(long propertyId, String code, Long ownId) {
    if (units.findByCode(propertyId, code).filter(u -> !u.getId().equals(ownId)).isPresent()) {
      throw codeTaken(code, null);
    }
  }

  private void save(RentalUnit unit, String code) {
    try {
      units.saveAndFlush(unit);
    } catch (DataIntegrityViolationException e) {
      if (String.valueOf(e.getMostSpecificCause().getMessage())
          .contains("uq_rental_unit_property_code")) {
        // someone else took the code since the check
        throw codeTaken(code, e);
      }
      throw e;
    }
  }

  private static BusinessException codeTaken(String code, Throwable cause) {
    return new BusinessException(
        "Das Kürzel „" + code + "“ ist in dieser Liegenschaft schon vergeben.", cause);
  }

  private void publishChange(RentalUnit unit) {
    events.publishEvent(new RentalUnitChangedEvent(unit.getId(), unit.getPropertyId()));
  }

  private List<UnitBlock> blocksOf(long rentalUnitId) {
    return blocks.findByRentalUnitIdInOrderByValidFromAsc(List.of(rentalUnitId));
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
