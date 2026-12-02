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
import de.immomaster.costs.CostTypeService;
import de.immomaster.costs.CostTypeSummary;
import jakarta.persistence.EntityManager;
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

/** Cost type catalog against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class CostTypeServiceTests {

  @Autowired CostTypeService costTypes;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
  }

  private CostTypeSummary byNumber(int betrkvNumber) {
    return costTypes.findAll().stream()
        .filter(t -> Integer.valueOf(betrkvNumber).equals(t.betrkvNumber()))
        .findFirst()
        .orElseThrow();
  }

  /** A property with a 2025 cost item of the given cost type. */
  private long propertyWithItemOf(long costTypeId) {
    long propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    jdbc.update(
        "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
            + " VALUES (?, 2025, ?, (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Posten')",
        propertyId,
        costTypeId);
    return propertyId;
  }

  @Test
  @DisplayName("F-30: the 17 BetrKV types come first in catalog order, custom types after them")
  void catalogOrder() {
    costTypes.create("Dachrinnenreinigung", true, false);
    costTypes.create("Antennenwartung", true, false);
    List<CostTypeSummary> all = costTypes.findAll();
    assertThat(all).hasSize(19);
    assertThat(all.subList(0, 17))
        .extracting(CostTypeSummary::betrkvNumber)
        .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17);
    assertThat(all.subList(17, 19))
        .extracting(CostTypeSummary::name)
        .containsExactly("Antennenwartung", "Dachrinnenreinigung");
    assertThat(all.get(17).isBetrkv()).isFalse();
  }

  @Test
  @DisplayName("F-30: a custom cost type has no BetrKV number and keeps its flags")
  void createCustom() {
    long id = costTypes.create("  Dachrinnenreinigung ", false, true);
    CostTypeSummary created = costTypes.findById(id).orElseThrow();
    assertThat(created.betrkvNumber()).isNull();
    assertThat(created.name()).isEqualTo("Dachrinnenreinigung");
    assertThat(created.allocatable()).isFalse();
    assertThat(created.heating()).isTrue();
    assertThat(costTypes.findById(-1)).isEmpty();
  }

  @Test
  @DisplayName("F-30: the name is required and unique regardless of case (German messages)")
  void nameRules() {
    assertThatThrownBy(() -> costTypes.create(" ", true, false))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Bezeichnung");
    assertThatThrownBy(() -> costTypes.create("x".repeat(201), true, false))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("200 Zeichen");
    assertThatThrownBy(() -> costTypes.create("WASSERVERSORGUNG", true, false))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gibt es schon");
    long id = costTypes.create("Dachrinnenreinigung", true, false);
    CostTypeSummary water = byNumber(2);
    assertThatThrownBy(
            () -> costTypes.update(water.id(), "dachrinnenreinigung", true, false, water.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gibt es schon");
    // renaming to its own name in other case is fine
    costTypes.update(
        id, "DACHRINNENREINIGUNG", true, false, costTypes.findById(id).orElseThrow().version());
  }

  @Test
  @DisplayName("F-30: the database also rejects a second name that differs only in case")
  void uniqueIndex() {
    assertThatThrownBy(() ->
            jdbc.update(
                "INSERT INTO cost_type (name, allocatable, heating) VALUES ('wasserversorgung', true, false)"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("F-30: name and flags of a BetrKV type can be changed, its number stays")
  void updateBetrkvType() {
    CostTypeSummary water = byNumber(2);
    costTypes.update(water.id(), "Wasser (kalt)", false, false, water.version());
    em.flush();
    em.clear();
    CostTypeSummary updated = costTypes.findById(water.id()).orElseThrow();
    assertThat(updated.betrkvNumber()).isEqualTo(2);
    assertThat(updated.name()).isEqualTo("Wasser (kalt)");
    assertThat(updated.allocatable()).isFalse();
    assertThat(updated.version()).isEqualTo(water.version() + 1);
    assertThatThrownBy(() -> costTypes.update(-1, "x", true, false, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @DisplayName("F-85: an update based on an outdated version is rejected")
  void optimisticLocking() {
    CostTypeSummary water = byNumber(2);
    costTypes.update(water.id(), "Wasser neu", true, false, water.version());
    em.flush();
    assertThatThrownBy(
            () -> costTypes.update(water.id(), "Wasser alt", true, false, water.version()))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName(
      "BR-08: changing a flag is rejected if a cost item of the type is in a released period")
  void lockOnFlagChange() {
    CostTypeSummary water = byNumber(2);
    long propertyId = propertyWithItemOf(water.id());
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(2025, 6, 1))));
    assertThatThrownBy(
            () -> costTypes.update(water.id(), water.name(), false, false, water.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
    // only the name changes: allowed, no effect on settlements
    costTypes.update(water.id(), "Wasserversorgung (Stadtwerke)", true, false, water.version());
    assertThat(events.stream(CostDataChangedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName(
      "2.3.3: changing a flag notifies settlement for every property and year using the type")
  void eventsOnFlagChange() {
    CostTypeSummary water = byNumber(2);
    long propertyId = propertyWithItemOf(water.id());
    costTypes.update(water.id(), water.name(), true, true, water.version());
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: management may read the catalog but not change it")
  void managementReadOnly() {
    assertThat(costTypes.findAll()).hasSize(17);
    CostTypeSummary water = byNumber(2);
    assertThatThrownBy(() -> costTypes.create("Neu", true, false))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> costTypes.update(water.id(), "x", true, false, water.version()))
        .isInstanceOf(AccessDeniedException.class);
  }
}
