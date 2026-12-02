package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.CostTypeService;
import de.immomaster.costs.CostTypeSummary;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cost type catalog (F-30).
 *
 * <p>{@link SettlementLock} comes from the settlement module. TODO(#93): inject it directly once
 * the bean exists, so a missing bean fails at startup.
 */
@Service
@Transactional(readOnly = true)
class CostTypeServiceImpl implements CostTypeService {

  private static final int MAX_NAME_LENGTH = 200;
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final CostTypeRepository costTypes;
  private final CostItemRepository costItems;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  CostTypeServiceImpl(
      CostTypeRepository costTypes,
      CostItemRepository costItems,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.costTypes = costTypes;
    this.costItems = costItems;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  public List<CostTypeSummary> findAll() {
    return costTypes.findAllByOrderByBetrkvNumberAscNameAsc().stream()
        .map(CostTypeServiceImpl::toSummary)
        .toList();
  }

  @Override
  public Optional<CostTypeSummary> findById(long id) {
    return costTypes.findById(id).map(CostTypeServiceImpl::toSummary);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(String name, boolean allocatable, boolean heating) {
    String cleanName = validName(name);
    if (costTypes.existsByNameIgnoreCase(cleanName)) {
      throw duplicateName(cleanName);
    }
    try {
      return costTypes.saveAndFlush(new CostType(null, cleanName, allocatable, heating)).getId();
    } catch (DataIntegrityViolationException e) {
      // created concurrently with the same name (unique index on lower(name))
      throw duplicateName(cleanName);
    }
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(
      long id, String name, boolean allocatable, boolean heating, long expectedVersion) {
    CostType costType =
        costTypes
            .findById(id)
            .orElseThrow(() -> new BusinessException("Die Kostenart wurde nicht gefunden."));
    if (costType.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("cost type " + id + " was changed meanwhile");
    }
    String cleanName = validName(name);
    if (costTypes.existsByNameIgnoreCaseAndIdNot(cleanName, id)) {
      throw duplicateName(cleanName);
    }
    boolean flagsChanged =
        costType.isAllocatable() != allocatable || costType.isHeating() != heating;
    List<PropertyYear> affected = flagsChanged ? costItems.findPropertyYearsUsing(id) : List.of();
    SettlementLock settlementLock = lock.getIfAvailable(SettlementLock::none);
    for (PropertyYear py : affected) {
      // a change of "umlagefähig"/"Heizkosten" changes the settlement of that year (BR-08)
      settlementLock.assertNotLocked(py.propertyId(), DateRange.ofYear(py.year()));
    }
    costType.update(cleanName, allocatable, heating);
    try {
      costTypes.saveAndFlush(costType);
    } catch (DataIntegrityViolationException e) {
      // renamed concurrently to the same name (unique index on lower(name))
      throw duplicateName(cleanName);
    }
    for (PropertyYear py : affected) {
      changes.changed(py.propertyId(), py.year());
    }
  }

  private static String validName(String name) {
    String clean = name == null ? "" : name.strip();
    if (clean.isEmpty()) {
      throw new BusinessException("Bitte eine Bezeichnung für die Kostenart angeben.");
    }
    if (clean.length() > MAX_NAME_LENGTH) {
      throw new BusinessException(
          "Die Bezeichnung darf höchstens " + MAX_NAME_LENGTH + " Zeichen lang sein.");
    }
    return clean;
  }

  private static BusinessException duplicateName(String name) {
    return new BusinessException(
        "Eine Kostenart mit der Bezeichnung „" + name + "“ gibt es schon.");
  }

  private static CostTypeSummary toSummary(CostType type) {
    return new CostTypeSummary(
        type.getId(),
        type.getBetrkvNumber(),
        type.getName(),
        type.isAllocatable(),
        type.isHeating(),
        type.getVersion());
  }
}
