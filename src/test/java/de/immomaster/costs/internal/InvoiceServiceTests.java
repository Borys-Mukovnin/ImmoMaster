package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.costs.CostItemService;
import de.immomaster.costs.InvoiceData;
import de.immomaster.costs.InvoiceDetails;
import de.immomaster.costs.InvoiceService;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** Invoices (F-32, E-09, BR-09, BR-08) against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class InvoiceServiceTests {

  @Autowired InvoiceService invoices;
  @Autowired CostItemService costItems;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;
  private long winter2025;
  private long winter2026;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    long winterService =
        jdbc.queryForObject("SELECT id FROM cost_type WHERE betrkv_number = 8", Long.class);
    long key = jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'NHN'", Long.class);
    // plain SQL, so the setup also works for roles that may not write cost items
    winter2025 = insertItem(2025, winterService, key);
    winter2026 = insertItem(2026, winterService, key);
  }

  private long insertItem(int year, long costTypeId, long keyId) {
    return jdbc.queryForObject(
        "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
            + " VALUES (?, ?, ?, ?, 'Winterdienst') RETURNING id",
        Long.class,
        propertyId,
        year,
        costTypeId,
        keyId);
  }

  private static InvoiceData data(
      String date, String number, String from, String to, String amount, Integer year) {
    return new InvoiceData(
        LocalDate.parse(date),
        number,
        LocalDate.parse(from),
        LocalDate.parse(to),
        amount == null ? null : Money.of(amount),
        year);
  }

  private static InvoiceData data2025(String amount) {
    return data("2025-03-01", "R-1", "2025-01-01", "2025-02-28", amount, null);
  }

  private InvoiceDetails invoice(long id) {
    em.flush();
    em.clear();
    return invoices.findById(id).orElseThrow();
  }

  private Money itemAmount(long costItemId) {
    em.flush();
    em.clear();
    return costItems.findById(costItemId).orElseThrow().amount();
  }

  private void lockYear(int year) {
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(year, 6, 1))));
  }

  @Test
  @DisplayName("F-32: an invoice keeps date, number, service period and amount")
  void create() {
    long id =
        invoices.create(
            winter2025, data("2025-03-01", "  R-1 ", "2025-01-01", "2025-02-28", "120.50", null));
    InvoiceDetails invoice = invoice(id);
    assertThat(invoice.costItemId()).isEqualTo(winter2025);
    assertThat(invoice.propertyId()).isEqualTo(propertyId);
    assertThat(invoice.settlementYear()).isEqualTo(2025);
    assertThat(invoice.invoiceDate()).isEqualTo(LocalDate.of(2025, 3, 1));
    assertThat(invoice.invoiceNumber()).isEqualTo("R-1");
    assertThat(invoice.servicePeriod())
        .isEqualTo(DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 2, 28)));
    assertThat(invoice.amount()).isEqualTo(Money.of("120.50"));
    assertThat(invoices.findById(-1)).isEmpty();
    assertThatThrownBy(() -> invoices.create(-1, data2025("1.00")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Kostenposition wurde nicht gefunden");
  }

  @Test
  @DisplayName(
      "F-32: item amount = sum of its invoices; items without or with 0-€ invoices are 0 €")
  void itemAmountIsSumOfInvoices() {
    assertThat(itemAmount(winter2025)).isEqualTo(Money.ZERO);
    invoices.create(winter2025, data2025("0.00"));
    assertThat(itemAmount(winter2025)).isEqualTo(Money.ZERO);
    assertThat(costItems.findById(winter2025).orElseThrow().hasInvoices()).isTrue();
    invoices.create(winter2025, data2025("120.50"));
    invoices.create(
        winter2025, data("2025-12-30", "R-3", "2025-03-01", "2025-12-31", "479.55", null));
    assertThat(itemAmount(winter2025)).isEqualTo(Money.of("600.05"));
    assertThat(costItems.findByPropertyAndYear(propertyId, 2025))
        .singleElement()
        .extracting(d -> d.amount())
        .isEqualTo(Money.of("600.05"));
    assertThat(costItems.findByPropertyAndYear(propertyId, 2026))
        .singleElement()
        .extracting(d -> d.amount())
        .isEqualTo(Money.ZERO);
    assertThat(invoices.findByCostItem(winter2025))
        .extracting(InvoiceDetails::invoiceNumber)
        .containsExactly("R-1", "R-1", "R-3");
  }

  @Test
  @DisplayName(
      "E-09: the settlement year comes from the end of the service period, not the invoice date")
  void settlementYearFromServicePeriod() {
    assertThat(InvoiceService.proposedSettlementYear(LocalDate.of(2025, 12, 31))).isEqualTo(2025);
    // invoice dated 12.01.2026 for winter service 2025, entered at the 2026 item
    long id =
        invoices.create(
            winter2026, data("2026-01-12", "WD-25", "2025-11-01", "2025-12-31", "300.00", null));
    InvoiceDetails invoice = invoice(id);
    assertThat(invoice.settlementYear()).isEqualTo(2025);
    assertThat(invoice.costItemId()).isEqualTo(winter2025);
    assertThat(itemAmount(winter2025)).isEqualTo(Money.of("300.00"));
    assertThat(itemAmount(winter2026)).isEqualTo(Money.ZERO);
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
  }

  @Test
  @DisplayName("E-09: the proposed settlement year can be overridden")
  void settlementYearOverride() {
    long id =
        invoices.create(
            winter2025, data("2026-01-12", "WD-25", "2025-11-01", "2026-01-31", "300.00", 2025));
    assertThat(invoice(id).costItemId()).isEqualTo(winter2025);
    assertThatThrownBy(() ->
            invoices.create(
                winter2025, data("2025-01-12", null, "2024-11-01", "2024-12-31", "10.00", null)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Abrechnungsjahr 2024")
        .hasMessageContaining("Winterdienst");
    assertThatThrownBy(() -> invoices.create(winter2025, data2025WithYear(1999)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zwischen 2000 und 2100");
  }

  private static InvoiceData data2025WithYear(int year) {
    return data("2025-03-01", null, "2025-01-01", "2025-02-28", "1.00", year);
  }

  @Test
  @DisplayName("E-09/F-32: changing the settlement year moves the invoice to that year's item")
  void updateMovesInvoice() {
    long id = invoices.create(winter2025, data2025("100.00"));
    InvoiceDetails before = invoice(id);
    events.clear();
    invoices.update(
        id, data("2025-03-02", null, "2025-01-01", "2025-02-28", "90.00", 2026), before.version());
    InvoiceDetails after = invoice(id);
    assertThat(after.costItemId()).isEqualTo(winter2026);
    assertThat(after.invoiceNumber()).isNull();
    assertThat(after.amount()).isEqualTo(Money.of("90.00"));
    assertThat(after.invoiceDate()).isEqualTo(LocalDate.of(2025, 3, 2));
    assertThat(itemAmount(winter2025)).isEqualTo(Money.ZERO);
    assertThat(itemAmount(winter2026)).isEqualTo(Money.of("90.00"));
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactlyInAnyOrder(
            new CostDataChangedEvent(propertyId, 2025), new CostDataChangedEvent(propertyId, 2026));
    assertThatThrownBy(() -> invoices.update(-1, data2025("1.00"), 0))
        .hasMessageContaining("Beleg wurde nicht gefunden");
  }

  @Test
  @DisplayName("E-09: an update without a settlement year keeps an overridden year")
  void updateKeepsOverriddenYear() {
    // service period ends in 2026, overridden to 2025
    InvoiceData overridden = data("2026-02-01", "WD", "2025-11-01", "2026-01-31", "300.00", 2025);
    long id = invoices.create(winter2025, overridden);
    long version = invoice(id).version();
    invoices.update(
        id, data("2026-02-01", "WD", "2025-11-01", "2026-01-31", "310.00", null), version);
    InvoiceDetails after = invoice(id);
    assertThat(after.costItemId()).isEqualTo(winter2025);
    assertThat(after.amount()).isEqualTo(Money.of("310.00"));
  }

  @Test
  @DisplayName("E-09: an update to a year without a matching cost item is rejected")
  void updateToYearWithoutItem() {
    long id = invoices.create(winter2025, data2025("100.00"));
    long version = invoice(id).version();
    assertThatThrownBy(() -> invoices.update(id, data2025WithYear(2024), version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Abrechnungsjahr 2024");
    assertThat(invoice(id).costItemId()).isEqualTo(winter2025);
  }

  @Test
  @DisplayName("F-32: an invoice can be deleted")
  void delete() {
    long id = invoices.create(winter2025, data2025("100.00"));
    long version = invoice(id).version();
    events.clear();
    invoices.delete(id, version);
    assertThat(invoices.findByCostItem(winter2025)).isEmpty();
    assertThat(itemAmount(winter2025)).isEqualTo(Money.ZERO);
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
    assertThatThrownBy(() -> invoices.delete(id, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Beleg wurde nicht gefunden");
  }

  @Test
  @DisplayName("BR-09: negative amounts are rejected with a German message")
  void negativeAmount() {
    assertThatThrownBy(() -> invoices.create(winter2025, data2025("-0.01")))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der Betrag des Belegs darf nicht negativ sein.");
    long id = invoices.create(winter2025, data2025("1.00"));
    long version = invoice(id).version();
    assertThatThrownBy(() -> invoices.update(id, data2025("-5.00"), version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht negativ");
  }

  @Test
  @DisplayName("F-32: required fields, closed service period and whole cents are checked")
  void validation() {
    assertThatThrownBy(() -> invoices.create(winter2025, null))
        .hasMessageContaining("Angaben zum Beleg");
    assertThatThrownBy(() -> invoices.create(winter2025, data2025(null)))
        .hasMessageContaining("Betrag des Belegs angeben");
    assertThatThrownBy(() ->
            invoices.create(winter2025, new InvoiceData(null, null, null, null, Money.ZERO, null)))
        .hasMessageContaining("Belegdatum");
    assertThatThrownBy(() ->
            invoices.create(
                winter2025,
                new InvoiceData(
                    LocalDate.of(2025, 1, 1),
                    null,
                    LocalDate.of(2025, 1, 1),
                    null,
                    Money.ZERO,
                    null)))
        .hasMessageContaining("Leistungszeitraums angeben");
    assertThatThrownBy(() ->
            invoices.create(
                winter2025, data("2025-03-01", null, "2025-02-01", "2025-01-31", "1.00", null)))
        .hasMessageContaining("nicht vor dem Beginn");
    assertThatThrownBy(() -> invoices.create(winter2025, data2025("1.005")))
        .hasMessageContaining("2 Nachkommastellen");
    assertThatThrownBy(() -> invoices.create(winter2025, data2025("1000000000000.00")))
        .hasMessageContaining("zu groß");
    assertThatThrownBy(() ->
            invoices.create(
                winter2025,
                data("2025-03-01", "x".repeat(101), "2025-01-01", "2025-02-28", "1", null)))
        .hasMessageContaining("100 Zeichen");
    assertThat(invoices.findByCostItem(winter2025)).isEmpty();
  }

  @Test
  @DisplayName("BR-08: invoices of a released or closed year cannot be added, changed or deleted")
  void lockedYear() {
    long id = invoices.create(winter2025, data2025("100.00"));
    long version = invoice(id).version();
    lockYear(2025);
    events.clear();
    assertThatThrownBy(() -> invoices.create(winter2025, data2025("1.00")))
        .isInstanceOf(SettlementPeriodLockedException.class);
    // an invoice for 2025 entered at the open 2026 item still goes to the locked year
    assertThatThrownBy(() -> invoices.create(winter2026, data2025("1.00")))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> invoices.update(id, data2025("2.00"), version))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> invoices.delete(id, version))
        .isInstanceOf(SettlementPeriodLockedException.class);
    // moving an invoice of an open year into the locked year
    long open =
        invoices.create(
            winter2026, data("2026-03-01", null, "2026-01-01", "2026-02-28", "5.00", null));
    long openVersion = invoice(open).version();
    events.clear();
    assertThatThrownBy(() -> invoices.update(open, data2025WithYear(2025), openVersion))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThat(events.stream(CostDataChangedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-85: a change based on an outdated version is rejected")
  void optimisticLocking() {
    long id = invoices.create(winter2025, data2025("100.00"));
    long version = invoice(id).version();
    invoices.update(id, data2025("110.00"), version);
    em.flush();
    assertThatThrownBy(() -> invoices.update(id, data2025("120.00"), version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> invoices.delete(id, version))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-32: management may read invoices but not change them (3.3.1)")
  void managementReadOnly() {
    assertThat(invoices.findByCostItem(winter2025)).isEmpty();
    assertThatThrownBy(() -> invoices.create(winter2025, data2025("1.00")))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> invoices.update(1, data2025("1.00"), 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> invoices.delete(1, 0)).isInstanceOf(AccessDeniedException.class);
  }
}
