package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.InvoiceData;
import de.immomaster.costs.InvoiceDetails;
import de.immomaster.costs.InvoiceService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invoices of cost items (F-32, E-09, BR-09, BR-08). See {@link InvoiceService} for the rules.
 *
 * <p>Like {@link CostItemServiceImpl}, the lock is checked for the calendar year (R-01 default).
 * TODO(#93): inject {@link SettlementLock} directly once the bean exists.
 */
@Service
@Transactional(readOnly = true)
class InvoiceServiceImpl implements InvoiceService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;
  // NUMERIC(14,2)
  private static final BigDecimal AMOUNT_LIMIT = new BigDecimal("1000000000000");

  private final InvoiceRepository invoices;
  private final CostItemRepository costItems;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  InvoiceServiceImpl(
      InvoiceRepository invoices,
      CostItemRepository costItems,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.invoices = invoices;
    this.costItems = costItems;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  public List<InvoiceDetails> findByCostItem(long costItemId) {
    return invoices.findByCostItemIdOrderByInvoiceDateAscIdAsc(costItemId).stream()
        .map(InvoiceServiceImpl::toDetails)
        .toList();
  }

  @Override
  public Optional<InvoiceDetails> findById(long id) {
    return invoices.findById(id).map(InvoiceServiceImpl::toDetails);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(long costItemId, InvoiceData data) {
    CostItem entered =
        costItems
            .findById(costItemId)
            .orElseThrow(() -> new BusinessException("Die Kostenposition wurde nicht gefunden."));
    Valid valid = validate(data, null);
    CostItem target = itemOfYear(entered, valid.settlementYear());
    assertNotLocked(target);
    Invoice invoice =
        new Invoice(
            target,
            valid.invoiceDate(),
            valid.invoiceNumber(),
            valid.servicePeriod(),
            valid.amount());
    long id = invoices.saveAndFlush(invoice).getId();
    changes.changed(target.getPropertyId(), target.getYear());
    return id;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(long id, InvoiceData data, long expectedVersion) {
    Invoice invoice = load(id, expectedVersion);
    CostItem previous = invoice.getCostItem();
    assertNotLocked(previous);
    Valid valid = validate(data, previous.getYear());
    CostItem target = itemOfYear(previous, valid.settlementYear());
    if (!target.getId().equals(previous.getId())) {
      assertNotLocked(target);
    }
    invoice.change(
        target, valid.invoiceDate(), valid.invoiceNumber(), valid.servicePeriod(), valid.amount());
    invoices.saveAndFlush(invoice);
    changes.changed(previous.getPropertyId(), previous.getYear());
    if (target.getYear() != previous.getYear()) {
      changes.changed(target.getPropertyId(), target.getYear());
    }
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void delete(long id, long expectedVersion) {
    Invoice invoice = load(id, expectedVersion);
    CostItem item = invoice.getCostItem();
    assertNotLocked(item);
    invoices.delete(invoice);
    invoices.flush();
    changes.changed(item.getPropertyId(), item.getYear());
  }

  private Invoice load(long id, long expectedVersion) {
    Invoice invoice =
        invoices
            .findById(id)
            .orElseThrow(() -> new BusinessException("Der Beleg wurde nicht gefunden."));
    if (invoice.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("invoice " + id + " was changed meanwhile");
    }
    return invoice;
  }

  /**
   * The item an invoice of the settlement year belongs to: the given item if the years match,
   * otherwise the item with the same cost type and name in that year (E-09).
   */
  private CostItem itemOfYear(CostItem item, int settlementYear) {
    if (item.getYear() == settlementYear) {
      return item;
    }
    return costItems
        .findIdentity(
            item.getPropertyId(), settlementYear, item.getCostType().getId(), item.getName())
        .orElseThrow(() ->
            new BusinessException(
                "Der Beleg gehört zum Abrechnungsjahr "
                    + settlementYear
                    + ", dort gibt es aber keine Kostenposition „"
                    + item.getName()
                    + "“. Bitte legen Sie sie zuerst an oder ändern Sie das"
                    + " Abrechnungsjahr."));
  }

  private void assertNotLocked(CostItem item) {
    lock.getIfAvailable(SettlementLock::none)
        .assertNotLocked(item.getPropertyId(), DateRange.ofYear(item.getYear()));
  }

  private static Valid validate(InvoiceData data, Integer currentYear) {
    if (data == null) {
      throw new BusinessException("Bitte die Angaben zum Beleg ausfüllen.");
    }
    if (data.invoiceDate() == null) {
      throw new BusinessException("Bitte das Belegdatum angeben.");
    }
    if (data.serviceFrom() == null || data.serviceTo() == null) {
      throw new BusinessException("Bitte Beginn und Ende des Leistungszeitraums angeben.");
    }
    if (data.serviceTo().isBefore(data.serviceFrom())) {
      throw new BusinessException(
          "Das Ende des Leistungszeitraums darf nicht vor dem Beginn liegen.");
    }
    String number = data.invoiceNumber() == null ? "" : data.invoiceNumber().strip();
    if (number.length() > 100) {
      throw new BusinessException("Die Belegnummer darf höchstens 100 Zeichen lang sein.");
    }
    Money amount = data.amount();
    if (amount == null) {
      throw new BusinessException("Bitte den Betrag des Belegs angeben.");
    }
    if (amount.isNegative()) {
      throw new BusinessException("Der Betrag des Belegs darf nicht negativ sein.");
    }
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException("Der Betrag darf höchstens 2 Nachkommastellen haben.");
    }
    if (amount.amount().compareTo(AMOUNT_LIMIT) >= 0) {
      throw new BusinessException("Der Betrag des Belegs ist zu groß.");
    }
    // explicit year > the stored year on update > the E-09 proposal
    int year;
    if (data.settlementYear() != null) {
      year = data.settlementYear();
    } else if (currentYear != null) {
      year = currentYear;
    } else {
      year = InvoiceService.proposedSettlementYear(data.serviceTo());
    }
    if (year < MIN_YEAR || year > MAX_YEAR) {
      throw new BusinessException(
          "Das Abrechnungsjahr muss zwischen " + MIN_YEAR + " und " + MAX_YEAR + " liegen.");
    }
    return new Valid(
        data.invoiceDate(),
        number.isEmpty() ? null : number,
        DateRange.of(data.serviceFrom(), data.serviceTo()),
        amount,
        year);
  }

  private static InvoiceDetails toDetails(Invoice invoice) {
    CostItem item = invoice.getCostItem();
    return new InvoiceDetails(
        invoice.getId(),
        item.getId(),
        item.getPropertyId(),
        item.getYear(),
        invoice.getInvoiceDate(),
        invoice.getInvoiceNumber(),
        invoice.getServicePeriod(),
        invoice.getAmount(),
        invoice.getVersion());
  }

  /** Validated, cleaned fields of an invoice. */
  private record Valid(
      LocalDate invoiceDate,
      String invoiceNumber,
      DateRange servicePeriod,
      Money amount,
      int settlementYear) {}
}
