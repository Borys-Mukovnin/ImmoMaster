package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemDetails;
import de.immomaster.costs.CostItemService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** Cost items (F-31, BR-08) against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class CostItemServiceTests {

  @Autowired CostItemService costItems;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;
  private long water;
  private long maintenance;
  private long keyA;
  private long keyB;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    water = costTypeId(2);
    maintenance = costTypeId(17);
    keyA = jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'WVZ'", Long.class);
    keyB = jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'NHN'", Long.class);
  }

  private long costTypeId(int betrkvNumber) {
    return jdbc.queryForObject(
        "SELECT id FROM cost_type WHERE betrkv_number = ?", Long.class, betrkvNumber);
  }

  private static CostItemData data(long costTypeId, long keyId, String name) {
    return new CostItemData(costTypeId, keyId, name, null, null, null, null);
  }

  private void addInvoice(long costItemId) {
    em.flush();
    jdbc.update(
        "INSERT INTO invoice (cost_item_id, invoice_date, service_from, service_to, amount)"
            + " VALUES (?, DATE '2025-03-01', DATE '2025-01-01', DATE '2025-12-31', 100.00)",
        costItemId);
  }

  private CostItemDetails details(long id) {
    em.flush();
    em.clear();
    return costItems.findById(id).orElseThrow();
  }

  private void lockYear(int year) {
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(year, 6, 1))));
  }

  @Test
  @DisplayName("F-31: a cost item keeps all its fields; the allocation factor defaults to 1.0")
  void create() {
    long id =
        costItems.create(
            propertyId,
            2025,
            new CostItemData(
                water,
                keyA,
                "  Kaltwasser ",
                "Wasser/Abwasser",
                "Stadtwerke",
                "V-123",
                new BigDecimal("0.85")));
    CostItemDetails item = details(id);
    assertThat(item.propertyId()).isEqualTo(propertyId);
    assertThat(item.year()).isEqualTo(2025);
    assertThat(item.data())
        .isEqualTo(
            new CostItemData(
                water,
                keyA,
                "Kaltwasser",
                "Wasser/Abwasser",
                "Stadtwerke",
                "V-123",
                new BigDecimal("0.850000")));
    assertThat(item.ended()).isFalse();
    assertThat(item.hasInvoices()).isFalse();

    long plain = costItems.create(propertyId, 2025, data(maintenance, keyB, "Wartung"));
    assertThat(details(plain).data().allocationFactor()).isEqualByComparingTo("1.0");
    assertThat(costItems.findById(-1)).isEmpty();
  }

  @Test
  @DisplayName("F-31: invalid fields are rejected with German messages")
  void validation() {
    assertThatThrownBy(() ->
            costItems.create(
                propertyId,
                2025,
                new CostItemData(water, keyA, "Wasser", null, null, null, BigDecimal.ZERO)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("größer als 0");
    assertThatThrownBy(() ->
            costItems.create(
                propertyId,
                2025,
                new CostItemData(water, keyA, "Wasser", null, null, null, new BigDecimal("-1"))))
        .hasMessageContaining("größer als 0");
    assertThatThrownBy(() ->
            costItems.create(
                propertyId,
                2025,
                new CostItemData(
                    water, keyA, "Wasser", null, null, null, new BigDecimal("0.1234567"))))
        .hasMessageContaining("Nachkommastellen");
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(water, keyA, "  ")))
        .hasMessageContaining("Bezeichnung");
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(-1, keyA, "X")))
        .hasMessageContaining("Kostenart wurde nicht gefunden");
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(water, -1, "X")))
        .hasMessageContaining("Umlageschlüssel wurde nicht gefunden");
    assertThatThrownBy(() ->
            costItems.create(
                propertyId, 2025, new CostItemData(null, keyA, "X", null, null, null, null)))
        .hasMessageContaining("Kostenart auswählen");
    assertThatThrownBy(() -> costItems.create(-1, 2025, data(water, keyA, "X")))
        .hasMessageContaining("Liegenschaft wurde nicht gefunden");
    assertThatThrownBy(() -> costItems.create(propertyId, 1999, data(water, keyA, "X")))
        .hasMessageContaining("zwischen 2000 und 2100");
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(water, keyA, "x".repeat(201))))
        .hasMessageContaining("höchstens 200");
  }

  @Test
  @DisplayName("F-31: a year has no two items with the same cost type and name (ignoring case)")
  void noDuplicates() {
    costItems.create(propertyId, 2025, data(water, keyA, "Wasser"));
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(water, keyB, "WASSER")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gibt es schon");
    // same name with another cost type, or in another year, is fine
    costItems.create(propertyId, 2025, data(maintenance, keyA, "Wasser"));
    costItems.create(propertyId, 2026, data(water, keyA, "Wasser"));
    long other = costItems.create(propertyId, 2025, data(water, keyA, "Abwasser"));
    CostItemDetails item = details(other);
    assertThatThrownBy(() -> costItems.update(other, data(water, keyA, "wasser"), item.version()))
        .hasMessageContaining("gibt es schon");
  }

  @Test
  @DisplayName("F-31: updating changes all fields but never property and year")
  void update() {
    long id = costItems.create(propertyId, 2025, data(water, keyA, "Wasser"));
    CostItemDetails before = details(id);
    costItems.update(
        id,
        new CostItemData(
            maintenance, keyB, "Wartung", "Technik", "Firma X", "R-9", new BigDecimal("2")),
        before.version());
    CostItemDetails after = details(id);
    assertThat(after.data().costTypeId()).isEqualTo(maintenance);
    assertThat(after.data().allocationKeyId()).isEqualTo(keyB);
    assertThat(after.data().name()).isEqualTo("Wartung");
    assertThat(after.data().costGroup()).isEqualTo("Technik");
    assertThat(after.data().allocationFactor()).isEqualByComparingTo("2");
    assertThat(after.year()).isEqualTo(2025);
    assertThat(after.version()).isEqualTo(before.version() + 1);
    // clearing optional fields
    costItems.update(id, data(maintenance, keyB, "Wartung"), after.version());
    assertThat(details(id).data().costGroup()).isNull();
    assertThatThrownBy(() -> costItems.update(-1, data(water, keyA, "X"), 0))
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @DisplayName("F-31: the database rejects a second item with the same cost type and name")
  void uniqueIndex() {
    costItems.create(propertyId, 2025, data(water, keyA, "Wasser"));
    em.flush();
    assertThatThrownBy(() ->
            jdbc.update(
                "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id,"
                    + " name) VALUES (?, 2025, ?, ?, 'WASSER')",
                propertyId,
                water,
                keyB))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-85: a change based on an outdated version is rejected")
  void optimisticLocking() {
    long id = costItems.create(propertyId, 2025, data(water, keyA, "Wasser"));
    long version = details(id).version();
    costItems.update(id, data(water, keyA, "Wasser neu"), version);
    em.flush();
    assertThatThrownBy(() -> costItems.update(id, data(water, keyA, "Wasser alt"), version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> costItems.setEnded(id, true, version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> costItems.delete(id, version))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("F-31: an item with invoices is ended instead of deleted; one without is deleted")
  void endInsteadOfDelete() {
    long withInvoice = costItems.create(propertyId, 2025, data(water, keyA, "Wasser"));
    addInvoice(withInvoice);
    CostItemDetails item = details(withInvoice);
    assertThat(item.hasInvoices()).isTrue();
    assertThat(costItems.findByPropertyAndYear(propertyId, 2025))
        .filteredOn(i -> i.id() == withInvoice)
        .singleElement()
        .extracting(CostItemDetails::hasInvoices)
        .isEqualTo(true);
    assertThatThrownBy(() -> costItems.delete(withInvoice, item.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("beenden");
    costItems.setEnded(withInvoice, true, item.version());
    assertThat(details(withInvoice).ended()).isTrue();
    // taking the end back
    costItems.setEnded(withInvoice, false, details(withInvoice).version());
    assertThat(details(withInvoice).ended()).isFalse();

    long withoutInvoice = costItems.create(propertyId, 2025, data(maintenance, keyA, "Wartung"));
    costItems.delete(withoutInvoice, details(withoutInvoice).version());
    assertThat(costItems.findById(withoutInvoice)).isEmpty();
  }

  @Test
  @DisplayName(
      "F-31: copy from the previous year takes non-ended items without invoices and no duplicates")
  void copyFromPreviousYear() {
    long kept =
        costItems.create(
            propertyId,
            2024,
            new CostItemData(
                water, keyA, "Wasser", "Gruppe", "Stadtwerke", "V-1", new BigDecimal("0.5")));
    addInvoice(kept);
    long ended = costItems.create(propertyId, 2024, data(maintenance, keyB, "Alte Wartung"));
    costItems.setEnded(ended, true, details(ended).version());
    costItems.create(propertyId, 2024, data(maintenance, keyB, "Aufzug"));
    // already in 2025 (other case): not duplicated
    costItems.create(propertyId, 2025, data(maintenance, keyA, "AUFZUG"));

    assertThat(costItems.copyFromPreviousYear(propertyId, 2025)).isEqualTo(1);
    em.flush();
    em.clear();

    List<CostItemDetails> items2025 = costItems.findByPropertyAndYear(propertyId, 2025);
    assertThat(items2025).extracting(i -> i.data().name()).containsExactly("AUFZUG", "Wasser");
    CostItemDetails copy = items2025.get(1);
    assertThat(copy.id()).isNotEqualTo(kept);
    assertThat(copy.data())
        .isEqualTo(
            new CostItemData(
                water, keyA, "Wasser", "Gruppe", "Stadtwerke", "V-1", new BigDecimal("0.500000")));
    assertThat(copy.hasInvoices()).isFalse();
    assertThat(copy.ended()).isFalse();
    // repeating the copy changes nothing
    assertThat(costItems.copyFromPreviousYear(propertyId, 2025)).isZero();
    // nothing to copy from an empty previous year
    assertThat(costItems.copyFromPreviousYear(propertyId, 2024)).isZero();
  }

  @Test
  @DisplayName("BR-08: every write into a released or closed year is rejected")
  void lock() {
    long id = costItems.create(propertyId, 2024, data(water, keyA, "Wasser"));
    long version = details(id).version();
    lockYear(2024);
    assertThatThrownBy(() -> costItems.create(propertyId, 2024, data(maintenance, keyA, "X")))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> costItems.update(id, data(water, keyA, "Neu"), version))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> costItems.setEnded(id, true, version))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> costItems.delete(id, version))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> costItems.copyFromPreviousYear(propertyId, 2024))
        .isInstanceOf(SettlementPeriodLockedException.class);
    // the next year is open: copying from the locked year into it is allowed
    assertThat(costItems.copyFromPreviousYear(propertyId, 2025)).isEqualTo(1);
  }

  @Test
  @DisplayName("F-31: every successful write notifies settlement for the property and year (2.3.3)")
  void events() {
    long id = costItems.create(propertyId, 2024, data(water, keyA, "Wasser"));
    costItems.update(id, data(water, keyA, "Wasser neu"), details(id).version());
    costItems.setEnded(id, true, details(id).version());
    long other = costItems.create(propertyId, 2024, data(maintenance, keyA, "Wartung"));
    costItems.delete(other, details(other).version());
    assertThat(events.stream(CostDataChangedEvent.class))
        .hasSize(5)
        .allMatch(e -> e.equals(new CostDataChangedEvent(propertyId, 2024)));

    costItems.create(propertyId, 2024, data(maintenance, keyA, "Aufzug"));
    costItems.copyFromPreviousYear(propertyId, 2025);
    costItems.copyFromPreviousYear(propertyId, 2025); // nothing copied: no event
    assertThat(events.stream(CostDataChangedEvent.class))
        .filteredOn(e -> e.year() == 2025)
        .hasSize(1);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-31: management may read cost items but not change them (3.3.1)")
  void managementReadOnly() {
    assertThat(costItems.findByPropertyAndYear(propertyId, 2025)).isEmpty();
    assertThatThrownBy(() -> costItems.create(propertyId, 2025, data(water, keyA, "X")))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> costItems.copyFromPreviousYear(propertyId, 2025))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> costItems.delete(1, 0)).isInstanceOf(AccessDeniedException.class);
  }
}
