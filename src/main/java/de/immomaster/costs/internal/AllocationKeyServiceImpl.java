package de.immomaster.costs.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationKeyService;
import de.immomaster.costs.AllocationKeySummary;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Allocation keys and their letter texts (E-19). */
@Service
@Transactional(readOnly = true)
class AllocationKeyServiceImpl implements AllocationKeyService {

  static final int MAX_NAME_LENGTH = 200;
  static final int MAX_DESCRIPTION_LENGTH = 1000;

  private final AllocationKeyRepository allocationKeys;

  AllocationKeyServiceImpl(AllocationKeyRepository allocationKeys) {
    this.allocationKeys = allocationKeys;
  }

  @Override
  public List<AllocationKeySummary> findAll() {
    return allocationKeys.findAllByOrderByCodeAsc().stream()
        .map(AllocationKeyServiceImpl::toSummary)
        .toList();
  }

  @Override
  public Optional<AllocationKeySummary> findById(long id) {
    return allocationKeys.findById(id).map(AllocationKeyServiceImpl::toSummary);
  }

  @Override
  public Optional<AllocationKeySummary> findByCode(String code) {
    return allocationKeys.findByCode(code).map(AllocationKeyServiceImpl::toSummary);
  }

  @Override
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void update(long id, String name, String description, long expectedVersion) {
    AllocationKey key =
        allocationKeys
            .findById(id)
            .orElseThrow(() -> new BusinessException("Der Umlageschlüssel wurde nicht gefunden."));
    if (key.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "allocation key " + id + " was changed meanwhile");
    }
    key.updateTexts(validName(name), validDescription(description));
    allocationKeys.saveAndFlush(key);
  }

  private static String validName(String name) {
    String clean = name == null ? "" : name.strip();
    if (clean.isEmpty()) {
      throw new BusinessException("Bitte eine Bezeichnung für den Umlageschlüssel angeben.");
    }
    if (clean.length() > MAX_NAME_LENGTH) {
      throw new BusinessException(
          "Die Bezeichnung darf höchstens " + MAX_NAME_LENGTH + " Zeichen lang sein.");
    }
    return clean;
  }

  private static String validDescription(String description) {
    String clean = description == null ? "" : description.strip();
    if (clean.length() > MAX_DESCRIPTION_LENGTH) {
      throw new BusinessException(
          "Die Erläuterung darf höchstens " + MAX_DESCRIPTION_LENGTH + " Zeichen lang sein.");
    }
    return clean.isEmpty() ? null : clean;
  }

  private static AllocationKeySummary toSummary(AllocationKey key) {
    return new AllocationKeySummary(
        key.getId(),
        key.getCode(),
        key.getName(),
        key.getAllocationMethod(),
        key.getDescription(),
        key.getVersion());
  }
}
