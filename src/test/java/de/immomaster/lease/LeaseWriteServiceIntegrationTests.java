package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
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
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** {@link LeaseWriteService} on {@code lease/lease-write.sql} (#28, F-10, UC-04). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/lease-write.sql")
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class LeaseWriteServiceIntegrationTests {

  private static final long PROPERTY = 8701;
  private static final long EG_L = 8711;
  private static final long GA_1 = 8712;
  private static final long SP_1 = 8713;
  private static final long OG_OTHER_PROPERTY = 8714;
  private static final long ANNA = 8721;
  private static final long BERND = 8722;
  private static final LocalDate START = LocalDate.of(2025, 3, 1);

  @Autowired LeaseWriteService writes;
  @Autowired LeaseService leases;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @PersistenceContext EntityManager em;

  /** Each call runs in its own transaction in the app; start the next one with a fresh context. */
  private void nextCall() {
    em.flush();
    em.clear();
  }

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private static ConditionData conditions(String baseRent, int householdSize) {
    return new ConditionData(
        Money.of(baseRent),
        Map.of(
            RentComponentType.PREPAYMENT_OPERATING, Money.of("120"),
            RentComponentType.PREPAYMENT_HEATING, Money.of("80")),
        householdSize);
  }

  /** A complete garage lease on GA_1 and SP_1 from {@link #START}, open-ended. */
  private static LeaseData garageLease() {
    return new LeaseData(
        LeaseType.GARAGE_PARKING,
        START,
        null,
        null,
        List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
        List.of(
            new LeaseUnitData(GA_1, null, Money.of("45")),
            new LeaseUnitData(SP_1, new BigDecimal("0.5"), null)),
        new ConditionData(Money.of("0"), Map.of(), 0));
  }

  private static LeaseData changed(LeaseData data, List<LeasePartyData> parties, String remark) {
    return new LeaseData(
        data.leaseType(),
        data.startDate(),
        data.endDate(),
        data.noticePeriodMonths(),
        parties,
        data.leaseUnits(),
        data.conditions(),
        remark);
  }

  /** A complete residential lease on EG_L that ends before V-2025-013 starts. */
  private static LeaseData flatLease(ConditionData conditions) {
    return new LeaseData(
        LeaseType.RESIDENTIAL,
        START,
        LocalDate.of(2025, 7, 31),
        3,
        List.of(
            new LeasePartyData(ANNA, PartyRole.MAIN_TENANT),
            new LeasePartyData(BERND, PartyRole.CO_TENANT)),
        List.of(new LeaseUnitData(EG_L, null, null)),
        conditions);
  }

  private static LeaseData with(LeaseData d, List<LeasePartyData> parties, List<LeaseUnitData> u) {
    return new LeaseData(
        d.leaseType(),
        d.startDate(),
        d.endDate(),
        d.noticePeriodMonths(),
        parties,
        u,
        d.conditions());
  }

  @Test
  @DisplayName("F-10: creates an active lease with number, parties, units and first conditions")
  void createsCompleteLease() {
    LeaseSaveResult result = writes.create(flatLease(conditions("650", 2)));

    LeaseSummary lease = result.lease();
    assertThat(lease.leaseNumber()).isEqualTo("V-2025-014");
    assertThat(lease.draft()).isFalse();
    assertThat(lease.propertyId()).isEqualTo(PROPERTY);
    assertThat(lease.term()).isEqualTo(DateRange.of(START, LocalDate.of(2025, 7, 31)));
    assertThat(result.warnings()).isEmpty();
    assertThat(leases.partiesOf(lease.id()))
        .extracting(
            LeasePartySummary::personId, LeasePartySummary::role, LeasePartySummary::validTo)
        .containsExactly(
            tuple(ANNA, PartyRole.MAIN_TENANT, LocalDate.of(2025, 7, 31)),
            tuple(BERND, PartyRole.CO_TENANT, LocalDate.of(2025, 7, 31)));
    assertThat(
            jdbc.queryForObject(
                "SELECT notice_period_months FROM lease WHERE id = ?", Integer.class, lease.id()))
        .isEqualTo(3);
  }

  @Test
  @DisplayName("BR-04: the first condition period starts with the lease and holds all components")
  void firstConditionPeriodStartsWithLease() {
    LeaseSaveResult result = writes.create(garageLease());
    long id = result.lease().id();

    assertThat(
            jdbc.queryForList(
                "SELECT valid_from, valid_to, household_size, change_reason FROM condition_period"
                    + " WHERE lease_id = ?",
                id))
        .singleElement()
        .satisfies(row -> {
          assertThat(row.get("valid_from").toString()).isEqualTo("2025-03-01");
          assertThat(row.get("valid_to")).isNull();
          assertThat(row.get("household_size")).isEqualTo(0);
          assertThat(row.get("change_reason")).isEqualTo("NEW_LEASE");
        });
    assertThat(leases.rentComponentsFor(id, YearMonth.of(2025, 3)))
        .extracting(MonthlyRentComponent::type, MonthlyRentComponent::monthlyAmount)
        .containsExactlyInAnyOrder(
            tuple(RentComponentType.BASE_RENT, Money.of("0")),
            tuple(RentComponentType.ADDITIONAL_RENT, Money.of("45")));
    assertThat(
            leases.leaseDetailsOfProperty(PROPERTY, DateRange.ofYear(2025)).stream()
                .filter(d -> d.lease().id() == id)
                .flatMap(d -> d.leaseUnits().stream())
                .toList())
        .as("share defaults to 1; units hold for the whole term")
        .extracting(
            LeaseUnitSummary::rentalUnitId,
            u -> u.share().stripTrailingZeros(),
            LeaseUnitSummary::active)
        .containsExactly(
            tuple(GA_1, BigDecimal.ONE, DateRange.from(START)),
            tuple(SP_1, new BigDecimal("0.5"), DateRange.from(START)));
  }

  @Test
  @DisplayName("F-10: prepayments are stored per type")
  void prepaymentsPerType() {
    long id = writes.create(flatLease(conditions("650", 2))).lease().id();

    assertThat(leases.rentComponentsFor(id, YearMonth.of(2025, 4)))
        .extracting(MonthlyRentComponent::type, MonthlyRentComponent::monthlyAmount)
        .containsExactly(
            tuple(RentComponentType.BASE_RENT, Money.of("650")),
            tuple(RentComponentType.PREPAYMENT_OPERATING, Money.of("120")),
            tuple(RentComponentType.PREPAYMENT_HEATING, Money.of("80")));
  }

  @Test
  @DisplayName("F-10: numbers count up per year of the lease start; other formats are ignored")
  void leaseNumbers() {
    assertThat(writes.create(flatLease(conditions("650", 2))).lease().leaseNumber())
        .isEqualTo("V-2025-014");
    assertThat(writes.create(garageLease()).lease().leaseNumber()).isEqualTo("V-2025-015");

    LeaseData nextYear =
        new LeaseData(
            LeaseType.RESIDENTIAL,
            LocalDate.of(2031, 1, 1),
            null,
            null,
            List.of(new LeasePartyData(BERND, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(OG_OTHER_PROPERTY, null, null)),
            conditions("500", 1));
    assertThat(writes.create(nextYear).lease().leaseNumber()).isEqualTo("V-2031-001");
  }

  @Test
  @DisplayName("F-10: publishes LeaseChangedEvent from the start date for the ledger")
  void publishesEvent() {
    long id = writes.create(garageLease()).lease().id();

    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(id, PROPERTY, START));
  }

  @Test
  @DisplayName("BR-02: a lease needs a party and a unit, start ≤ end and one property")
  void br02() {
    LeaseData flat = flatLease(conditions("650", 2));
    assertThatThrownBy(() -> writes.create(with(flat, List.of(), flat.leaseUnits())))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Ein Mietvertrag braucht mindestens eine Vertragspartei.");
    assertThatThrownBy(() -> writes.create(with(flat, flat.parties(), List.of())))
        .hasMessage("Ein Mietvertrag braucht mindestens eine Mieteinheit.");
    assertThatThrownBy(() ->
            writes.create(
                with(
                    flat,
                    flat.parties(),
                    List.of(
                        new LeaseUnitData(GA_1, null, null),
                        new LeaseUnitData(OG_OTHER_PROPERTY, null, null)))))
        .hasMessage("Alle Mieteinheiten eines Vertrags müssen zur selben Liegenschaft gehören.");
    assertThatThrownBy(() ->
            writes.create(
                new LeaseData(
                    LeaseType.RESIDENTIAL,
                    START,
                    START.minusDays(1),
                    null,
                    flat.parties(),
                    flat.leaseUnits(),
                    flat.conditions())))
        .hasMessage("Das Mietende darf nicht vor dem Mietbeginn liegen.");
    assertThat(events.stream(LeaseChangedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-10: units, persons and shares are checked")
  void unitsPersonsAndShares() {
    LeaseData flat = flatLease(conditions("650", 2));
    assertThatThrownBy(() ->
            writes.create(with(flat, flat.parties(), List.of(new LeaseUnitData(-1L, null, null)))))
        .hasMessage("Eine gewählte Mieteinheit existiert nicht.");
    assertThatThrownBy(() ->
            writes.create(
                with(
                    flat,
                    List.of(new LeasePartyData(-1L, PartyRole.MAIN_TENANT)),
                    flat.leaseUnits())))
        .hasMessage("Die gewählte Person existiert nicht.");
    assertThatThrownBy(() ->
            writes.create(
                with(
                    flat,
                    List.of(
                        new LeasePartyData(ANNA, PartyRole.MAIN_TENANT),
                        new LeasePartyData(ANNA, PartyRole.CO_TENANT)),
                    flat.leaseUnits())))
        .hasMessage("Eine Person ist mehrfach als Vertragspartei angegeben.");
    assertThatThrownBy(() ->
            writes.create(
                with(
                    flat,
                    flat.parties(),
                    List.of(
                        new LeaseUnitData(EG_L, null, null), new LeaseUnitData(EG_L, null, null)))))
        .hasMessage("Eine Mieteinheit ist mehrfach im Vertrag angegeben.");
    for (String share : List.of("0", "1.5", "0.12345")) {
      assertThatThrownBy(() ->
              writes.create(
                  with(
                      flat,
                      flat.parties(),
                      List.of(new LeaseUnitData(EG_L, new BigDecimal(share), null)))))
          .as("share %s", share)
          .hasMessageStartingWith("Der Anteil einer Mieteinheit");
    }
  }

  @Test
  @DisplayName("F-82: a draft whose party was anonymized meanwhile can't be activated or saved")
  void draftWithAnonymizedPartyStaysDraft() {
    LeaseData flat = flatLease(conditions("650", 2));
    LeaseSaveResult draft = writes.saveDraft(null, null, flat);
    long id = draft.lease().id();
    jdbc.update("UPDATE person SET anonymized_on = '2026-12-01' WHERE id = ?", ANNA);
    em.flush();
    em.clear();

    assertThatThrownBy(() -> writes.activate(id, draft.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die gewählte Person existiert nicht.");
    em.clear();
    // the test transaction spans both calls: the failed activation already raised the version
    long version = jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, id);
    assertThatThrownBy(() -> writes.saveDraft(id, version, flat))
        .hasMessage("Die gewählte Person existiert nicht.");
    em.clear();
    assertThat(leases.findById(id).orElseThrow().draft()).isTrue();
  }

  @Test
  @DisplayName("F-82: an anonymized person can't become a party of a new lease or a draft")
  void rejectsAnonymizedParty() {
    jdbc.update("UPDATE person SET anonymized_on = '2026-12-01' WHERE id = ?", ANNA);
    LeaseData flat = flatLease(conditions("650", 2));
    assertThat(flat.parties()).extracting(LeasePartyData::personId).contains(ANNA);
    assertThatThrownBy(() -> writes.create(flat))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die gewählte Person existiert nicht.");
    assertThatThrownBy(() -> writes.saveDraft(null, null, flat))
        .hasMessage("Die gewählte Person existiert nicht.");
    assertThatThrownBy(() -> writes.check(null, flat, true))
        .as("also when only checking the form")
        .hasMessage("Die gewählte Person existiert nicht.");
  }

  @Test
  @DisplayName("F-16: an occupied unit is rejected with the hint to the conflicting lease")
  void occupancyChecked() {
    LeaseData overlapping =
        new LeaseData(
            LeaseType.RESIDENTIAL,
            START,
            null,
            null,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(EG_L, null, null)),
            conditions("650", 2));

    assertThatThrownBy(() -> writes.create(overlapping))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessage(
            "Einheit EG_L ist vom 01.08.2025 bis unbefristet durch Vertrag V-2025-013 belegt.");
  }

  @Test
  @DisplayName("BR-09: amounts ≥ 0 in cents, household size ≥ 0, hint at 0 for residential")
  void br09() {
    assertThatThrownBy(() -> writes.create(flatLease(conditions("-1", 2))))
        .hasMessage("Die Kaltmiete darf nicht negativ sein.");
    assertThatThrownBy(() -> writes.create(flatLease(conditions("650.005", 2))))
        .hasMessage("Die Kaltmiete darf höchstens zwei Nachkommastellen haben.");
    assertThatThrownBy(() -> writes.create(flatLease(conditions("650", -1))))
        .hasMessage("Die Anzahl der Personen im Haushalt darf nicht negativ sein.");
    assertThatThrownBy(() ->
            writes.create(
                flatLease(
                    new ConditionData(
                        Money.of("650"),
                        Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("-5")),
                        2))))
        .hasMessage("Eine Vorauszahlung darf nicht negativ sein.");
    assertThatThrownBy(() ->
            writes.create(
                flatLease(
                    new ConditionData(
                        Money.of("650"), Map.of(RentComponentType.BASE_RENT, Money.of("5")), 2))))
        .hasMessage("Als Vorauszahlung sind nur Vorauszahlungsarten erlaubt.");

    assertThat(writes.create(flatLease(conditions("650", 0))).warnings())
        .containsExactly(
            "Hinweis: Für den Wohnraummietvertrag sind 0 Personen im Haushalt erfasst. Bitte"
                + " prüfen, ob das korrekt ist.");
    assertThat(writes.create(garageLease()).warnings()).as("no hint for a garage").isEmpty();
  }

  @Test
  @DisplayName("BR-08: a term reaching into a released settlement period is rejected (UC-04 7c)")
  void br08() {
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);

    assertThatThrownBy(() -> writes.create(garageLease()))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @DisplayName("F-10: a draft is saved without the complete checks and without an event")
  void draftWithoutCompleteChecks() {
    LeaseData firstStep =
        new LeaseData(
            LeaseType.GARAGE_PARKING,
            START,
            null,
            null,
            List.of(),
            List.of(new LeaseUnitData(GA_1, null, null)),
            null);

    LeaseSaveResult draft = writes.saveDraft(null, null, firstStep);

    assertThat(draft.lease().draft()).isTrue();
    assertThat(draft.lease().leaseNumber()).isEqualTo("V-2025-014");
    assertThat(events.stream(LeaseChangedEvent.class)).isEmpty();
    assertThatThrownBy(() -> writes.activate(draft.lease().id(), draft.version()))
        .hasMessage("Ein Mietvertrag braucht mindestens eine Vertragspartei.");
  }

  @Test
  @DisplayName("F-10: a stored draft is replaced, then activated with all checks and the event")
  void draftReplacedAndActivated() {
    LeaseSaveResult first =
        writes.saveDraft(
            null,
            null,
            new LeaseData(
                LeaseType.GARAGE_PARKING,
                START,
                null,
                null,
                List.of(),
                List.of(new LeaseUnitData(SP_1, null, null)),
                null));
    long id = first.lease().id();
    nextCall();

    LeaseSaveResult second = writes.saveDraft(id, first.version(), garageLease());
    assertThat(second.version()).isGreaterThan(first.version());
    assertThat(second.lease().leaseNumber()).isEqualTo(first.lease().leaseNumber());
    nextCall();
    assertThatThrownBy(() -> writes.saveDraft(id, first.version(), garageLease()))
        .as("F-85: stale version")
        .isInstanceOf(OptimisticLockingFailureException.class);
    em.clear();

    LeaseSaveResult active = writes.activate(id, second.version());

    assertThat(active.lease().draft()).isFalse();
    assertThat(leases.rentComponentsFor(id, YearMonth.of(2025, 3)))
        .extracting(MonthlyRentComponent::type, MonthlyRentComponent::monthlyAmount)
        .containsExactlyInAnyOrder(
            tuple(RentComponentType.BASE_RENT, Money.of("0")),
            tuple(RentComponentType.ADDITIONAL_RENT, Money.of("45")));
    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(id, PROPERTY, START));
    assertThatThrownBy(() -> writes.saveDraft(id, active.version(), garageLease()))
        .hasMessageContaining("ist kein Entwurf mehr");
  }

  @Test
  @DisplayName("F-16: a draft reserves its units, so a second lease on them is rejected")
  void draftReservesUnits() {
    writes.saveDraft(null, null, garageLease());

    assertThatThrownBy(() -> writes.create(garageLease()))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("Vertragsentwurf V-2025-014");
  }

  @Test
  @DisplayName("F-10: notice period defaults to 3 months and must not be negative")
  void noticePeriod() {
    long id = writes.create(garageLease()).lease().id();
    assertThat(
            jdbc.queryForObject(
                "SELECT notice_period_months FROM lease WHERE id = ?", Integer.class, id))
        .isEqualTo(3);

    LeaseData negative =
        new LeaseData(
            LeaseType.RESIDENTIAL,
            START,
            LocalDate.of(2025, 7, 31),
            -1,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(EG_L, null, null)),
            conditions("650", 2));
    assertThatThrownBy(() -> writes.create(negative))
        .hasMessage("Die Kündigungsfrist muss zwischen 0 und 120 Monaten liegen.");
  }

  @Test
  @DisplayName("F-10/BR-09: additional rent per unit, ≥ 0, and only together with conditions")
  void additionalRent() {
    LeaseData twoGarageRents =
        with(
            garageLease(),
            garageLease().parties(),
            List.of(
                new LeaseUnitData(GA_1, null, Money.of("45")),
                new LeaseUnitData(SP_1, new BigDecimal("0.50000"), Money.of("20"))));
    long id = writes.create(twoGarageRents).lease().id();
    assertThat(leases.rentComponentsFor(id, YearMonth.of(2025, 3)))
        .filteredOn(c -> c.type() == RentComponentType.ADDITIONAL_RENT)
        .extracting(MonthlyRentComponent::monthlyAmount)
        .containsExactlyInAnyOrder(Money.of("45"), Money.of("20"));

    assertThatThrownBy(() ->
            writes.create(
                with(
                    flatLease(conditions("650", 2)),
                    flatLease(conditions("650", 2)).parties(),
                    List.of(new LeaseUnitData(EG_L, null, Money.of("-1"))))))
        .hasMessage("Die Zusatzmiete darf nicht negativ sein.");
    assertThatThrownBy(() ->
            writes.saveDraft(
                null,
                null,
                new LeaseData(
                    LeaseType.GARAGE_PARKING,
                    START.plusYears(3),
                    null,
                    null,
                    List.of(),
                    List.of(new LeaseUnitData(OG_OTHER_PROPERTY, null, Money.of("45"))),
                    null)))
        .hasMessage(
            "Die Zusatzmiete kann erst zusammen mit den Konditionen (Kaltmiete, Personen)"
                + " gespeichert werden.");
  }

  @Test
  @DisplayName("F-10: activation needs conditions; unknown leases and stale versions are rejected")
  void activationEdges() {
    LeaseSaveResult draft =
        writes.saveDraft(
            null,
            null,
            new LeaseData(
                LeaseType.GARAGE_PARKING,
                START,
                null,
                null,
                garageLease().parties(),
                List.of(new LeaseUnitData(GA_1, null, null)),
                null));
    long id = draft.lease().id();

    assertThatThrownBy(() -> writes.activate(id, draft.version()))
        .hasMessage("Bitte die Konditionen (Kaltmiete, Personen) erfassen.");
    assertThatThrownBy(() -> writes.activate(id, draft.version() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> writes.activate(-1, 0)).hasMessage("Der Mietvertrag existiert nicht.");
  }

  @Test
  @DisplayName("F-85: saveDraft and activate return the version that is stored")
  void returnedVersionMatchesStoredVersion() {
    LeaseSaveResult draft = writes.saveDraft(null, null, garageLease());
    long id = draft.lease().id();
    LeaseSaveResult replaced = writes.saveDraft(id, draft.version(), garageLease());
    assertThat(replaced.version()).isEqualTo(storedVersion(id));

    LeaseSaveResult active = writes.activate(id, replaced.version());

    assertThat(active.version()).isEqualTo(storedVersion(id)).isGreaterThan(replaced.version());
  }

  private long storedVersion(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  @Test
  @DisplayName("BR-08: activation is locked like creation; saving a draft is not")
  void br08OnActivation() {
    LeaseSaveResult draft = writes.saveDraft(null, null, garageLease());
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);

    LeaseSaveResult saved = writes.saveDraft(draft.lease().id(), draft.version(), garageLease());

    assertThatThrownBy(() -> writes.activate(draft.lease().id(), saved.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("3.3.1: an administrator may create leases")
  void adminAllowed() {
    assertThat(writes.create(garageLease()).lease().draft()).isFalse();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: management may not create, save or activate leases")
  void managementDenied() {
    assertThatThrownBy(() -> writes.create(garageLease()))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> writes.saveDraft(null, null, garageLease()))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> writes.activate(-1, 0)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> writes.check(null, garageLease(), false))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> writes.findDraft(-1)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @DisplayName("F-16, UC-17: check runs the save checks without saving anything")
  void checkSavesNothing() {
    LeaseData occupied =
        new LeaseData(
            LeaseType.RESIDENTIAL,
            LocalDate.of(2025, 12, 1),
            null,
            null,
            List.of(),
            List.of(new LeaseUnitData(EG_L, null, null)),
            null);
    int before = jdbc.queryForObject("SELECT count(*) FROM lease", Integer.class);

    assertThatThrownBy(() -> writes.check(null, occupied, false))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("V-2025-013");
    assertThat(writes.check(null, garageLease(), true)).as("garage: no household hint").isEmpty();
    assertThatThrownBy(() -> writes.check(null, changed(garageLease(), List.of(), null), true))
        .hasMessageContaining("mindestens eine Vertragspartei");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM lease", Integer.class)).isEqualTo(before);
  }

  @Test
  @DisplayName(
      "F-10: a stored draft is loaded with its version, fields and remark; active leases are not")
  void findDraft() {
    LeaseData data =
        new LeaseData(
            LeaseType.GARAGE_PARKING,
            START,
            null,
            6,
            List.of(new LeasePartyData(ANNA, PartyRole.MAIN_TENANT)),
            List.of(new LeaseUnitData(GA_1, null, Money.of("45"))),
            new ConditionData(Money.of("10"), Map.of(), 1),
            "  Übergabe am 28.02.  ");
    LeaseSaveResult saved = writes.saveDraft(null, null, data);
    nextCall();

    LeaseDraft draft = writes.findDraft(saved.lease().id()).orElseThrow();

    assertThat(draft.version()).isEqualTo(saved.version());
    assertThat(draft.lease().leaseNumber()).isEqualTo(saved.lease().leaseNumber());
    assertThat(draft.data().remark()).isEqualTo("Übergabe am 28.02.");
    assertThat(draft.data().noticePeriodMonths()).isEqualTo(6);
    assertThat(draft.data().leaseUnits())
        .extracting(LeaseUnitData::rentalUnitId, u -> u.additionalRent().amount().toPlainString())
        .containsExactly(tuple(GA_1, "45.00"));
    assertThat(writes.findDraft(8731)).as("V-2025-013 is active").isEmpty();
    assertThat(writes.findDraft(-1)).isEmpty();
  }

  @Test
  @DisplayName("F-10: the remark is stored and limited to 1000 characters")
  void remark() {
    LeaseData base = garageLease();
    LeaseSaveResult created =
        writes.create(changed(base, base.parties(), "Schlüssel beim Hausmeister"));
    assertThat(
            jdbc.queryForObject(
                "SELECT remark FROM lease WHERE id = ?", String.class, created.lease().id()))
        .isEqualTo("Schlüssel beim Hausmeister");

    assertThatThrownBy(
            () -> writes.saveDraft(null, null, changed(base, base.parties(), "x".repeat(1001))))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Bemerkung darf höchstens 1000 Zeichen lang sein.");
  }
}
