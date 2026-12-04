package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

/** {@link LeaseWriteService#importLease} on {@code lease/lease-write.sql} (#143, F-83). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/lease-write.sql")
@RecordApplicationEvents
@WithMockUser(roles = "ADMIN")
class LeaseImportTests {

  private static final long PROPERTY = 8701;
  private static final long EG_L = 8711;
  private static final long GA_1 = 8712;
  private static final long SP_1 = 8713;
  private static final long OG_OTHER_PROPERTY = 8714;
  private static final long ANNA = 8721;
  private static final LocalDate START = LocalDate.of(2024, 1, 1);
  private static final LocalDate RAISE = LocalDate.of(2025, 1, 1);

  @Autowired LeaseWriteService writes;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @PersistenceContext EntityManager em;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  /** Garage GA_1 with additional rent, parking space SP_1, rent raised on 01.01.2025. */
  private static LeaseImportData garages(String number, List<ConditionPeriodData> periods) {
    return new LeaseImportData(
        number,
        LeaseType.GARAGE_PARKING,
        START,
        null,
        1,
        List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
        List.of(new LeaseUnitData(GA_1, null, null), new LeaseUnitData(SP_1, null, null)),
        periods);
  }

  private static ConditionPeriodData period(LocalDate from, String baseRent, String garageRent) {
    return new ConditionPeriodData(
        from,
        1,
        Money.of(baseRent),
        Map.of(GA_1, Money.of(garageRent)),
        Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("10")));
  }

  private static List<ConditionPeriodData> twoPeriods() {
    return List.of(period(RAISE, "60", "25"), period(START, "50", "20"));
  }

  private LeaseImportException rejected(LeaseImportData data) {
    return catchThrowableOfType(LeaseImportException.class, () -> writes.importLease(data));
  }

  @Test
  @DisplayName("F-83: imports a lease with its number and gapless condition periods (BR-04)")
  void importsLease() {
    LeaseSaveResult result = writes.importLease(garages("ALT-0815", twoPeriods()));

    long id = result.lease().id();
    assertThat(result.lease().leaseNumber()).isEqualTo("ALT-0815");
    assertThat(result.lease().draft()).isFalse();
    assertThat(result.warnings()).isEmpty();
    em.flush();
    assertThat(
            jdbc.queryForList(
                "SELECT valid_from, valid_to, change_reason FROM condition_period"
                    + " WHERE lease_id = ? ORDER BY valid_from",
                id))
        .extracting(r -> r.get("valid_from").toString(), r -> String.valueOf(r.get("valid_to")))
        .containsExactly(tuple("2024-01-01", "2024-12-31"), tuple("2025-01-01", "null"));
    assertThat(
            jdbc.queryForList(
                "SELECT cp.valid_from, rc.component_type, rc.monthly_amount, lu.rental_unit_id"
                    + " FROM rent_component rc"
                    + " JOIN condition_period cp ON cp.id = rc.condition_period_id"
                    + " LEFT JOIN lease_unit lu ON lu.id = rc.lease_unit_id"
                    + " WHERE cp.lease_id = ? AND rc.component_type = 'ADDITIONAL_RENT'"
                    + " ORDER BY cp.valid_from",
                id))
        .extracting(
            r -> r.get("valid_from").toString(),
            r -> r.get("monthly_amount").toString(),
            r -> ((Number) r.get("rental_unit_id")).longValue())
        .containsExactly(tuple("2024-01-01", "20.00", GA_1), tuple("2025-01-01", "25.00", GA_1));
    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(id, PROPERTY, START));
  }

  @Test
  @DisplayName("F-82: an anonymized party is rejected and named as the field")
  void anonymizedParty() {
    jdbc.update("UPDATE person SET anonymized_on = '2026-12-01' WHERE id = ?", ANNA);
    LeaseImportException e = rejected(garages("ALT-0816", twoPeriods()));
    assertThat(e.field()).isEqualTo(LeaseImportField.PARTIES);
    assertThat(e).hasMessage("Die gewählte Person existiert nicht.");
  }

  @Test
  @DisplayName("F-83: a lease number that exists is rejected and named as the field")
  void existingNumber() {
    LeaseImportException e = rejected(garages("V-2025-013", twoPeriods()));
    assertThat(e.field()).isEqualTo(LeaseImportField.LEASE_NUMBER);
    assertThat(e.leaseNumber()).isEqualTo("V-2025-013");
    assertThat(e).hasMessage("Die Vertragsnummer V-2025-013 ist schon vergeben.");
    assertThat(rejected(garages("v-2025-013", twoPeriods())).field())
        .isEqualTo(LeaseImportField.LEASE_NUMBER);
    assertThat(rejected(garages(" ", twoPeriods())).field())
        .isEqualTo(LeaseImportField.LEASE_NUMBER);
    assertThat(rejected(garages("X".repeat(31), twoPeriods())).getMessage())
        .contains("höchstens 30 Zeichen");
  }

  @Test
  @DisplayName("F-83: numbers generated later continue after an imported V-<year>-<NNN> number")
  void generatedNumbersDoNotCollide() {
    writes.importLease(
        new LeaseImportData(
            "V-2025-040",
            LeaseType.RESIDENTIAL,
            LocalDate.of(2025, 2, 1),
            LocalDate.of(2025, 7, 31),
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(EG_L, null, null)),
            List.of(
                new ConditionPeriodData(
                    LocalDate.of(2025, 2, 1), 1, Money.of("500"), Map.of(), Map.of()))));

    LeaseSaveResult created =
        writes.create(
            new LeaseData(
                LeaseType.GARAGE_PARKING,
                LocalDate.of(2025, 3, 1),
                null,
                null,
                List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
                List.of(new LeaseUnitData(GA_1, null, null)),
                new ConditionData(Money.of("40"), Map.of(), 1)));
    assertThat(created.lease().leaseNumber()).isEqualTo("V-2025-041");
  }

  @Test
  @DisplayName("F-83, BR-04: condition periods must start with the lease, once per day, within it")
  void conditionPeriodRules() {
    LeaseImportException late =
        rejected(garages("ALT-1", List.of(period(LocalDate.of(2024, 2, 1), "50", "20"))));
    assertThat(late.field()).isEqualTo(LeaseImportField.VALID_FROM);
    assertThat(late.conditionValidFrom()).isEqualTo(LocalDate.of(2024, 2, 1));
    assertThat(late).hasMessageContaining("mit dem Mietbeginn beginnen");

    LeaseImportException twice =
        rejected(garages("ALT-1", List.of(period(START, "50", "20"), period(START, "60", "20"))));
    assertThat(twice).hasMessageContaining("am selben Tag");

    LeaseImportData ended =
        new LeaseImportData(
            "ALT-1",
            LeaseType.GARAGE_PARKING,
            START,
            LocalDate.of(2024, 6, 30),
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(GA_1, null, null)),
            List.of(period(START, "50", "20"), period(LocalDate.of(2024, 7, 1), "60", "20")));
    assertThat(rejected(ended)).hasMessageContaining("nach dem Mietende");

    assertThat(rejected(garages("ALT-1", List.of())).field())
        .isEqualTo(LeaseImportField.VALID_FROM);
  }

  @Test
  @DisplayName("F-83, BR-09: amounts and household size are checked per condition period")
  void amountsPerPeriod() {
    LeaseImportException negative =
        rejected(garages("ALT-2", List.of(period(START, "50", "20"), period(RAISE, "-1", "20"))));
    assertThat(negative.field()).isEqualTo(LeaseImportField.BASE_RENT);
    assertThat(negative.conditionValidFrom()).isEqualTo(RAISE);
    assertThat(negative).hasMessage("Die Kaltmiete darf nicht negativ sein.");

    ConditionPeriodData foreignUnit =
        new ConditionPeriodData(START, 1, Money.of("50"), Map.of(EG_L, Money.of("5")), Map.of());
    assertThat(rejected(garages("ALT-2", List.of(foreignUnit))).field())
        .isEqualTo(LeaseImportField.ADDITIONAL_RENT);

    ConditionPeriodData baseRentAsPrepayment =
        new ConditionPeriodData(
            START, 1, Money.of("50"), Map.of(), Map.of(RentComponentType.BASE_RENT, Money.of("5")));
    assertThat(rejected(garages("ALT-2", List.of(baseRentAsPrepayment))).field())
        .isEqualTo(LeaseImportField.PREPAYMENTS);

    ConditionPeriodData noHousehold =
        new ConditionPeriodData(START, null, Money.of("50"), Map.of(), Map.of());
    assertThat(rejected(garages("ALT-2", List.of(noHousehold))).field())
        .isEqualTo(LeaseImportField.HOUSEHOLD_SIZE);
  }

  @Test
  @DisplayName("F-83, BR-09: 0 persons in a residential lease is a hint, given once")
  void householdHint() {
    LeaseSaveResult result =
        writes.importLease(
            new LeaseImportData(
                "ALT-3",
                LeaseType.RESIDENTIAL,
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2025, 7, 31),
                null,
                List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
                List.of(new LeaseUnitData(EG_L, null, null)),
                List.of(
                    new ConditionPeriodData(
                        LocalDate.of(2025, 1, 1), 0, Money.of("500"), Map.of(), Map.of()),
                    new ConditionPeriodData(
                        LocalDate.of(2025, 4, 1), 0, Money.of("520"), Map.of(), Map.of()))));
    assertThat(result.warnings()).singleElement().asString().contains("0 Personen");
  }

  @Test
  @DisplayName("F-83, BR-02: parties and units are checked like a new lease, with the field")
  void partiesAndUnits() {
    LeaseImportData noParty =
        new LeaseImportData(
            "ALT-4",
            LeaseType.GARAGE_PARKING,
            START,
            null,
            null,
            List.of(),
            List.of(new LeaseUnitData(GA_1, null, null)),
            List.of(period(START, "50", "20")));
    assertThat(rejected(noParty).field()).isEqualTo(LeaseImportField.PARTIES);

    LeaseImportData twoProperties =
        new LeaseImportData(
            "ALT-4",
            LeaseType.RESIDENTIAL,
            START,
            null,
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(
                new LeaseUnitData(GA_1, null, null),
                new LeaseUnitData(OG_OTHER_PROPERTY, null, null)),
            List.of(new ConditionPeriodData(START, 1, Money.of("50"), Map.of(), Map.of())));
    LeaseImportException e = rejected(twoProperties);
    assertThat(e.field()).isEqualTo(LeaseImportField.LEASE_UNITS);
    assertThat(e).hasMessageContaining("selben Liegenschaft");

    LeaseImportData rentOnUnit =
        new LeaseImportData(
            "ALT-4",
            LeaseType.GARAGE_PARKING,
            START,
            null,
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(GA_1, null, Money.of("20"))),
            List.of(period(START, "50", "20")));
    assertThat(rejected(rentOnUnit).field()).isEqualTo(LeaseImportField.LEASE_UNITS);

    LeaseImportData endBeforeStart =
        new LeaseImportData(
            "ALT-4",
            LeaseType.GARAGE_PARKING,
            START,
            START.minusDays(1),
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(GA_1, null, null)),
            List.of(period(START, "50", "20")));
    assertThat(rejected(endBeforeStart).field()).isEqualTo(LeaseImportField.END_DATE);
  }

  @Test
  @DisplayName("F-83, BR-03: an occupied unit is rejected with the conflict as cause")
  void occupancyConflict() {
    LeaseImportData overlapping =
        new LeaseImportData(
            "ALT-5",
            LeaseType.RESIDENTIAL,
            LocalDate.of(2025, 6, 1),
            null,
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(EG_L, null, null)),
            List.of(
                new ConditionPeriodData(
                    LocalDate.of(2025, 6, 1), 1, Money.of("500"), Map.of(), Map.of())));
    LeaseImportException e = rejected(overlapping);
    assertThat(e.field()).isEqualTo(LeaseImportField.LEASE_UNITS);
    assertThat(e).hasCauseInstanceOf(OccupancyConflictException.class);
    assertThat(e).hasMessageContaining("V-2025-013");
  }

  @Test
  @DisplayName("F-83, BR-03: two imported leases of the same file may not occupy the same unit")
  void conflictWithinImport() {
    writes.importLease(garages("ALT-9", twoPeriods()));
    LeaseImportException e = rejected(garages("ALT-10", twoPeriods()));
    assertThat(e.field()).isEqualTo(LeaseImportField.LEASE_UNITS);
    assertThat(e).hasMessageContaining("ALT-9");
  }

  @Test
  @DisplayName("F-83, BR-08: a term in a released settlement period is rejected at the start date")
  void settlementLock() {
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);
    LeaseImportException e = rejected(garages("ALT-6", twoPeriods()));
    assertThat(e.field()).isEqualTo(LeaseImportField.START_DATE);
    assertThat(e).hasCauseInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @DisplayName("F-83: runs in the caller's transaction, so a rollback removes the imported lease")
  void joinsCallerTransaction() {
    writes.importLease(garages("ALT-7", twoPeriods()));
    TestTransaction.flagForRollback();
    TestTransaction.end();

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease WHERE lease_number = 'ALT-7'", Integer.class))
        .isZero();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-83: management may not import leases")
  void managementDenied() {
    assertThatThrownBy(() -> writes.importLease(garages("ALT-8", twoPeriods())))
        .isInstanceOf(AccessDeniedException.class);
  }
}
