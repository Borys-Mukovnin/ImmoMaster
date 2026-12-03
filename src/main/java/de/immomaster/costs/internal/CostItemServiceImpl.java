package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemDetails;
import de.immomaster.costs.CostItemService;
import de.immomaster.masterdata.PropertyService;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cost items per property and settlement year (F-31, BR-08). See {@link CostItemService} for the
 * rules.
 *
 * <p>The lock is checked for the calendar year, the R-01 default settlement period. {@link
 * SettlementLock} comes from the settlement module. TODO(#93): inject it directly once the bean
 * exists, so a missing bean fails at startup.
 */
@Service
@Transactional(readOnly = true)
class CostItemServiceImpl implements CostItemService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;
  private static final int FACTOR_SCALE = 6;
  private static final BigDecimal FACTOR_LIMIT = new BigDecimal("1000000");

  private final CostItemRepository costItems;
  private final CostTypeRepository costTypes;
  private final AllocationKeyRepository allocationKeys;
  private final InvoiceRepository invoices;
  private final PropertyService properties;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  CostItemServiceImpl(
      CostItemRepository costItems,
      CostTypeRepository costTypes,
      AllocationKeyRepository allocationKeys,
      InvoiceRepository invoices,
      PropertyService properties,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.costItems = costItems;
    this.costTypes = costTypes;
    this.allocationKeys = allocationKeys;
    this.invoices = invoices;
    this.properties = properties;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  public List<CostItemDetails> findByPropertyAndYear(long propertyId, int year) {
    Map<Long, InvoiceRepository.InvoiceTotal> totals =
        invoices.totalsPerCostItem(propertyId, year).stream()
            .collect(Collectors.toMap(InvoiceRepository.InvoiceTotal::getCostItemId, t -> t));
    return costItems.findByPropertyIdAndYearOrderByNameAsc(propertyId, year).stream()
        .map(item -> {
          InvoiceRepository.InvoiceTotal total = totals.get(item.getId());
          return total == null
              ? toDetails(item, false, Money.ZERO)
              : toDetails(item, total.getInvoiceCount() > 0, Money.of(total.getTotal()));
        })
        .toList();
  }

  @Override
  public Optional<CostItemDetails> findById(long id) {
    return costItems
        .findById(id)
        .map(item ->
            toDetails(
                item,
                invoices.existsByCostItemId(item.getId()),
                Money.of(invoices.sumByCostItemId(item.getId()))));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(long propertyId, int year, CostItemData data) {
    requireProperty(propertyId);
    requireYear(year);
    assertNotLocked(propertyId, year);
    Valid valid = validate(data);
    if (costItems.existsIdentity(propertyId, year, valid.costType().getId(), valid.name(), -1)) {
      throw duplicate(valid.name(), year);
    }
    CostItem item =
        new CostItem(propertyId, year, valid.costType(), valid.allocationKey(), valid.name());
    apply(item, valid);
    long id;
    try {
      id = costItems.saveAndFlush(item).getId();
    } catch (DataIntegrityViolationException e) {
      // created concurrently with the same identity (unique index uq_cost_item_identity)
      throw duplicate(valid.name(), year);
    }
    changes.changed(propertyId, year);
    return id;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(long id, CostItemData data, long expectedVersion) {
    CostItem item = load(id, expectedVersion);
    assertNotLocked(item.getPropertyId(), item.getYear());
    Valid valid = validate(data);
    if (costItems.existsIdentity(
        item.getPropertyId(), item.getYear(), valid.costType().getId(), valid.name(), id)) {
      throw duplicate(valid.name(), item.getYear());
    }
    item.reassign(valid.costType(), valid.allocationKey(), valid.name());
    apply(item, valid);
    try {
      costItems.saveAndFlush(item);
    } catch (DataIntegrityViolationException e) {
      // changed concurrently to the same identity (unique index uq_cost_item_identity)
      throw duplicate(valid.name(), item.getYear());
    }
    changes.changed(item.getPropertyId(), item.getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void setEnded(long id, boolean ended, long expectedVersion) {
    CostItem item = load(id, expectedVersion);
    assertNotLocked(item.getPropertyId(), item.getYear());
    if (item.isEnded() == ended) {
      return;
    }
    item.setEnded(ended);
    changes.changed(item.getPropertyId(), item.getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void delete(long id, long expectedVersion) {
    CostItem item = load(id, expectedVersion);
    assertNotLocked(item.getPropertyId(), item.getYear());
    if (invoices.existsByCostItemId(id)) {
      throw new BusinessException(
          "Die Kostenposition hat Belege und kann nicht gelöscht werden."
              + " Bitte beenden Sie sie stattdessen.");
    }
    try {
      costItems.delete(item);
      costItems.flush();
    } catch (DataIntegrityViolationException e) {
      // still referenced, e.g. by stored results of a calculated settlement (settlement_line)
      throw new BusinessException(
          "Die Kostenposition wird in einer berechneten Abrechnung verwendet und kann nicht"
              + " gelöscht werden. Bitte beenden Sie sie stattdessen.");
    }
    changes.changed(item.getPropertyId(), item.getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public int copyFromPreviousYear(long propertyId, int year) {
    requireProperty(propertyId);
    requireYear(year);
    assertNotLocked(propertyId, year);
    Set<String> existing = new HashSet<>();
    for (CostItem item : costItems.findByPropertyIdAndYearOrderByNameAsc(propertyId, year)) {
      existing.add(key(item));
    }
    int copied = 0;
    for (CostItem previous :
        costItems.findByPropertyIdAndYearOrderByNameAsc(propertyId, year - 1)) {
      if (!previous.isEnded() && existing.add(key(previous))) {
        costItems.save(previous.copyFor(year));
        copied++;
      }
    }
    try {
      costItems.flush();
    } catch (DataIntegrityViolationException e) {
      // copied or added concurrently (unique index uq_cost_item_identity)
      throw new BusinessException(
          "Die Kostenpositionen für "
              + year
              + " wurden gerade gleichzeitig geändert. Bitte laden Sie die Seite neu und"
              + " versuchen Sie es noch einmal.");
    }
    if (copied > 0) {
      changes.changed(propertyId, year);
    }
    return copied;
  }

  private CostItem load(long id, long expectedVersion) {
    CostItem item =
        costItems
            .findById(id)
            .orElseThrow(() -> new BusinessException("Die Kostenposition wurde nicht gefunden."));
    if (item.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("cost item " + id + " was changed meanwhile");
    }
    return item;
  }

  private void requireProperty(long propertyId) {
    if (properties.findById(propertyId).isEmpty()) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
  }

  private static void requireYear(int year) {
    if (year < MIN_YEAR || year > MAX_YEAR) {
      throw new BusinessException(
          "Das Abrechnungsjahr muss zwischen " + MIN_YEAR + " und " + MAX_YEAR + " liegen.");
    }
  }

  // TODO(#93): check the days of the property's settlement period instead of the calendar year once
  // settlement exposes them, so non-calendar periods (R-01) are locked correctly.
  private void assertNotLocked(long propertyId, int year) {
    lock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, DateRange.ofYear(year));
  }

  private Valid validate(CostItemData data) {
    if (data == null) {
      throw new BusinessException("Bitte die Angaben zur Kostenposition ausfüllen.");
    }
    if (data.costTypeId() == null) {
      throw new BusinessException("Bitte eine Kostenart auswählen.");
    }
    CostType costType =
        costTypes
            .findById(data.costTypeId())
            .orElseThrow(() -> new BusinessException("Die Kostenart wurde nicht gefunden."));
    if (data.allocationKeyId() == null) {
      throw new BusinessException("Bitte einen Umlageschlüssel auswählen.");
    }
    AllocationKey allocationKey =
        allocationKeys
            .findById(data.allocationKeyId())
            .orElseThrow(() -> new BusinessException("Der Umlageschlüssel wurde nicht gefunden."));
    String name = optional(data.name(), 200, "Die Bezeichnung");
    if (name == null) {
      throw new BusinessException("Bitte eine Bezeichnung für die Kostenposition angeben.");
    }
    return new Valid(
        costType,
        allocationKey,
        name,
        optional(data.costGroup(), 100, "Die Kostengruppe"),
        optional(data.contractor(), 200, "Der Vertragspartner"),
        optional(data.reference(), 100, "Die Referenz"),
        validFactor(data.allocationFactor()));
  }

  private static BigDecimal validFactor(BigDecimal factor) {
    if (factor == null) {
      return CostItemDetails.DEFAULT_ALLOCATION_FACTOR;
    }
    if (factor.signum() <= 0) {
      throw new BusinessException("Der Umlagefaktor muss größer als 0 sein.");
    }
    if (factor.stripTrailingZeros().scale() > FACTOR_SCALE) {
      throw new BusinessException(
          "Der Umlagefaktor darf höchstens " + FACTOR_SCALE + " Nachkommastellen haben.");
    }
    if (factor.compareTo(FACTOR_LIMIT) >= 0) {
      throw new BusinessException("Der Umlagefaktor ist zu groß.");
    }
    return factor;
  }

  /** Strips the value; blank becomes null. */
  private static String optional(String value, int maxLength, String label) {
    String clean = value == null ? "" : value.strip();
    if (clean.isEmpty()) {
      return null;
    }
    if (clean.length() > maxLength) {
      throw new BusinessException(label + " darf höchstens " + maxLength + " Zeichen lang sein.");
    }
    return clean;
  }

  private static void apply(CostItem item, Valid valid) {
    item.setCostGroup(valid.costGroup());
    item.setContractor(valid.contractor());
    item.setReference(valid.reference());
    item.setAllocationFactor(valid.allocationFactor());
  }

  // like lower() of the unique index; rare differences (e.g. ß) are caught by the index itself
  private static String key(CostItem item) {
    return item.getCostType().getId() + "|" + item.getName().toLowerCase(Locale.ROOT);
  }

  private static BusinessException duplicate(String name, int year) {
    return new BusinessException(
        "Für " + year + " gibt es schon eine Kostenposition „" + name + "“ dieser Kostenart.");
  }

  private static CostItemDetails toDetails(CostItem item, boolean hasInvoices, Money amount) {
    return new CostItemDetails(
        item.getId(),
        item.getPropertyId(),
        item.getYear(),
        new CostItemData(
            item.getCostType().getId(),
            item.getAllocationKey().getId(),
            item.getName(),
            item.getCostGroup(),
            item.getContractor(),
            item.getReference(),
            item.getAllocationFactor()),
        item.isEnded(),
        hasInvoices,
        amount,
        item.getVersion());
  }

  /** Validated, cleaned fields of a cost item. */
  private record Valid(
      CostType costType,
      AllocationKey allocationKey,
      String name,
      String costGroup,
      String contractor,
      String reference,
      BigDecimal allocationFactor) {}
}
