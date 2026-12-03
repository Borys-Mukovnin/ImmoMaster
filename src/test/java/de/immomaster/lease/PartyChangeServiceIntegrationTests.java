package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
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

/** {@link PartyChangeService} on {@code lease/party-change.sql}; every test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql({"/lease/condition-change.sql", "/lease/party-change.sql"})
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class PartyChangeServiceIntegrationTests {

  private static final long PROPERTY = 8401;
  private static final long LEASE = 8431;
  private static final long DRAFT = 8433;
  private static final long FIXED_TERM = 8441;
  private static final long GARAGE = 8442;
  private static final long MIA = 8421;
  private static final long CECILE = 8422;
  private static final long DAMIANO = 8423;
  private static final long NORA = 8424;
  private static final long ANONYMIZED = 8425;
  private static final LocalDate START = LocalDate.of(2025, 1, 1);
  private static final LocalDate YEAR_END = LocalDate.of(2025, 12, 31);
  private static final LocalDate NOV = LocalDate.of(2025, 11, 1);
  private static final LocalDate OCT_31 = LocalDate.of(2025, 10, 31);

  @Autowired PartyChangeService changes;
  @Autowired LeaseService leases;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  @Test
  @DisplayName("F-12: a co-tenant joins from a day on; the lease and the other party stay")
  void coTenantJoins() {
    LeaseSaveResult result = add(LEASE, NORA, PartyRole.CO_TENANT, NOV);

    assertThat(leases.partiesOf(LEASE))
        .containsExactly(
            new LeasePartySummary(MIA, PartyRole.MAIN_TENANT, START, null),
            new LeasePartySummary(NORA, PartyRole.CO_TENANT, NOV, null));
    assertThat(result.version()).isEqualTo(version(LEASE));
    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(LEASE, PROPERTY, NOV));
  }

  @Test
  @DisplayName("F-12: a co-tenant leaves; the entry stays in the history")
  void coTenantLeaves() {
    end(FIXED_TERM, DAMIANO, START, OCT_31);

    assertThat(leases.partiesOf(FIXED_TERM))
        .containsExactly(
            new LeasePartySummary(CECILE, PartyRole.MAIN_TENANT, START, YEAR_END),
            new LeasePartySummary(DAMIANO, PartyRole.CO_TENANT, START, OCT_31));
    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(FIXED_TERM, PROPERTY, NOV));
  }

  @Test
  @DisplayName("F-12, § 563 BGB: a person enters the same lease when the only tenant dies")
  void entryAfterDeath() {
    add(LEASE, NORA, PartyRole.MAIN_TENANT, NOV);
    LeaseSaveResult result = end(LEASE, MIA, START, OCT_31);

    assertThat(leases.partiesOf(LEASE))
        .containsExactly(
            new LeasePartySummary(MIA, PartyRole.MAIN_TENANT, START, OCT_31),
            new LeasePartySummary(NORA, PartyRole.MAIN_TENANT, NOV, null));
    assertThat(result.warnings()).noneMatch(w -> w.contains("keinen Hauptmieter"));
  }

  @Test
  @DisplayName("BR-02: the last party can't leave while the lease goes on, not even for a day")
  void needsPartyOnEveryDay() {
    assertThatThrownBy(() -> end(LEASE, MIA, START, OCT_31))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Ab dem 01.11.2025 hätte der Vertrag keine Vertragspartei.");
    em.clear();

    add(LEASE, NORA, PartyRole.MAIN_TENANT, NOV.plusDays(1));
    assertThatThrownBy(() -> end(LEASE, MIA, START, OCT_31))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("01.11.2025");
  }

  @Test
  @DisplayName("BR-02: in a fixed term the other party covers the rest; then that one has to stay")
  void fixedTerm() {
    end(FIXED_TERM, CECILE, START, OCT_31);

    assertThatThrownBy(() -> end(FIXED_TERM, DAMIANO, START, LocalDate.of(2025, 12, 30)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("31.12.2025");
  }

  @Test
  @DisplayName("F-12: a co-tenant becomes main tenant; the old entry ends the day before")
  void roleChange() {
    LeaseSaveResult left = end(FIXED_TERM, CECILE, START, OCT_31);
    assertThat(left.warnings()).anyMatch(w -> w.contains("Ab dem 01.11.2025 gibt es keinen Haupt"));

    LeaseSaveResult changed = add(FIXED_TERM, DAMIANO, PartyRole.MAIN_TENANT, NOV);

    assertThat(changed.warnings()).noneMatch(w -> w.contains("keinen Hauptmieter"));
    assertThat(leases.partiesOf(FIXED_TERM))
        .containsExactly(
            new LeasePartySummary(CECILE, PartyRole.MAIN_TENANT, START, OCT_31),
            new LeasePartySummary(DAMIANO, PartyRole.CO_TENANT, START, OCT_31),
            new LeasePartySummary(DAMIANO, PartyRole.MAIN_TENANT, NOV, YEAR_END));
  }

  @Test
  @DisplayName("F-12: a wrong role is corrected by adding the person again from the same day")
  void correctRole() {
    add(LEASE, NORA, PartyRole.CO_TENANT, NOV);
    add(LEASE, NORA, PartyRole.MAIN_TENANT, NOV);

    assertThat(leases.partiesOf(LEASE))
        .containsExactly(
            new LeasePartySummary(MIA, PartyRole.MAIN_TENANT, START, null),
            new LeasePartySummary(NORA, PartyRole.MAIN_TENANT, NOV, null));
  }

  @Test
  @DisplayName("F-12: an entry made by mistake is removed, but never the last party (BR-02)")
  void remove() {
    add(LEASE, NORA, PartyRole.CO_TENANT, NOV);
    changes.removeParty(LEASE, version(LEASE), NORA, NOV);
    nextCall();

    assertThat(leases.partiesOf(LEASE))
        .containsExactly(new LeasePartySummary(MIA, PartyRole.MAIN_TENANT, START, null));
    verify(lock, times(2)).assertNotLocked(PROPERTY, DateRange.from(NOV));
    assertRejected(
        () -> changes.removeParty(LEASE, version(LEASE), MIA, START),
        "Ab dem 01.01.2025 hätte der Vertrag keine Vertragspartei");
    assertRejected(
        () -> changes.removeParty(LEASE, version(LEASE), NORA, NOV), "gehört nicht zu diesem");
  }

  @Test
  @DisplayName("F-12: the hint about a missing main tenant also looks at later days")
  void missingMainTenantLater() {
    end(FIXED_TERM, CECILE, START, OCT_31);

    assertThat(end(FIXED_TERM, CECILE, START, LocalDate.of(2025, 11, 30)).warnings())
        .anyMatch(w -> w.contains("Ab dem 01.12.2025 gibt es keinen Hauptmieter"));
  }

  @Test
  @DisplayName("F-12: a role change also works if the lease end was set after the party was added")
  void roleChangeAfterLeaseEndWasSet() {
    jdbc.update("UPDATE lease_party SET valid_to = NULL WHERE lease_id = ?", FIXED_TERM);

    add(FIXED_TERM, DAMIANO, PartyRole.MAIN_TENANT, NOV);

    assertThat(leases.partiesOf(FIXED_TERM))
        .contains(
            new LeasePartySummary(DAMIANO, PartyRole.CO_TENANT, START, OCT_31),
            new LeasePartySummary(DAMIANO, PartyRole.MAIN_TENANT, NOV, YEAR_END));
    assertRejected(() -> end(FIXED_TERM, CECILE, START, YEAR_END), "unverändert");
  }

  @Test
  @DisplayName("BR-08, F-12: the checked days and the event cover exactly the changed days")
  void affectedDays() {
    add(LEASE, NORA, PartyRole.CO_TENANT, NOV);
    verify(lock).assertNotLocked(PROPERTY, DateRange.from(NOV));
    end(LEASE, NORA, NOV, LocalDate.of(2025, 11, 30));
    verify(lock).assertNotLocked(PROPERTY, DateRange.from(LocalDate.of(2025, 12, 1)));
    end(LEASE, NORA, NOV, YEAR_END);
    verify(lock).assertNotLocked(PROPERTY, DateRange.of(LocalDate.of(2025, 12, 1), YEAR_END));
    end(LEASE, NORA, NOV, null);
    verify(lock).assertNotLocked(PROPERTY, DateRange.from(YEAR_END.plusDays(1)));
    assertThat(events.stream(LeaseChangedEvent.class).map(LeaseChangedEvent::affectedFrom))
        .containsExactly(
            NOV, LocalDate.of(2025, 12, 1), LocalDate.of(2025, 12, 1), YEAR_END.plusDays(1));
  }

  @Test
  @DisplayName("F-12: a wrong end is corrected or removed; a person can leave and join again")
  void correctEnd() {
    end(FIXED_TERM, DAMIANO, START, OCT_31);
    end(FIXED_TERM, DAMIANO, START, LocalDate.of(2025, 9, 30));
    add(FIXED_TERM, DAMIANO, PartyRole.CO_TENANT, NOV);

    assertThatThrownBy(() -> end(FIXED_TERM, DAMIANO, START, null))
        .as("would overlap the new entry")
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Damiano Mieter14b ist in diesem Zeitraum schon Vertragspartei");
    assertThat(events.stream(LeaseChangedEvent.class).map(LeaseChangedEvent::affectedFrom))
        .containsExactly(NOV, LocalDate.of(2025, 10, 1), NOV);
  }

  @Test
  @DisplayName("F-12: removing the end lets the party stay until the lease ends")
  void removeEnd() {
    end(FIXED_TERM, DAMIANO, START, OCT_31);
    end(FIXED_TERM, DAMIANO, START, null);

    assertThat(leases.partiesOf(FIXED_TERM))
        .contains(new LeasePartySummary(DAMIANO, PartyRole.CO_TENANT, START, YEAR_END));
  }

  @Test
  @DisplayName("E-18: the household size stays; a hint reminds of it for residential leases only")
  void householdSizeStays() {
    LeaseSaveResult result = add(LEASE, NORA, PartyRole.CO_TENANT, NOV);

    assertThat(leases.conditionHistory(LEASE))
        .singleElement()
        .satisfies(p -> assertThat(p.householdSize()).isEqualTo(2));
    assertThat(result.warnings()).singleElement().asString().contains("Personen im Haushalt");
    assertThat(add(GARAGE, NORA, PartyRole.CO_TENANT, NOV).warnings()).isEmpty();
  }

  @Test
  @DisplayName("F-12: invalid input is rejected with a German message")
  void invalidInput() {
    assertRejected(() -> add(LEASE, null, PartyRole.CO_TENANT, NOV), "Person und Rolle");
    assertRejected(() -> add(LEASE, NORA, null, NOV), "Person und Rolle");
    assertRejected(() -> add(LEASE, NORA, PartyRole.CO_TENANT, null), "gültig ab");
    assertRejected(
        () -> add(FIXED_TERM, NORA, PartyRole.CO_TENANT, YEAR_END.plusDays(1)),
        "innerhalb der Vertragslaufzeit liegen (01.01.2025 bis 31.12.2025)");
    assertRejected(() -> add(LEASE, 99_999_999L, PartyRole.CO_TENANT, NOV), "existiert nicht");
    assertRejected(() -> add(LEASE, ANONYMIZED, PartyRole.CO_TENANT, NOV), "existiert nicht");
    assertRejected(() -> add(LEASE, MIA, PartyRole.MAIN_TENANT, NOV), "schon Vertragspartei");
    assertRejected(() -> end(LEASE, NORA, NOV, YEAR_END), "gehört nicht zu diesem Vertrag");
    assertRejected(() -> end(FIXED_TERM, DAMIANO, START, YEAR_END), "unverändert");
    assertRejected(() -> end(FIXED_TERM, DAMIANO, START, YEAR_END.plusDays(1)), "gültig bis");
    assertRejected(() -> add(DRAFT, NORA, PartyRole.CO_TENANT, NOV), "Entwurf");
  }

  @Test
  @DisplayName("F-12: the end may not be before the start of the party")
  void endBeforeStart() {
    add(LEASE, NORA, PartyRole.CO_TENANT, NOV);

    assertRejected(() -> end(LEASE, NORA, NOV, OCT_31), "nicht vor dem Beginn am 01.11.2025");
  }

  @Test
  @DisplayName("BR-08, F-46: no change with effect in a released period; checks the changed days")
  void releasedPeriod() {
    end(FIXED_TERM, DAMIANO, START, OCT_31);
    verify(lock).assertNotLocked(PROPERTY, DateRange.of(NOV, YEAR_END));

    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);
    assertThatThrownBy(() -> add(LEASE, NORA, PartyRole.CO_TENANT, NOV))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> end(FIXED_TERM, DAMIANO, START, null))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    long stale = version(LEASE);
    add(LEASE, NORA, PartyRole.CO_TENANT, NOV);

    assertThatThrownBy(() -> changes.changePartyEnd(LEASE, stale, NORA, NOV, YEAR_END))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: MANAGEMENT may not change parties")
  void managementMayNot() {
    assertThatThrownBy(() -> add(LEASE, NORA, PartyRole.CO_TENANT, NOV))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> end(FIXED_TERM, DAMIANO, START, OCT_31))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> changes.removeParty(FIXED_TERM, 0, DAMIANO, START))
        .isInstanceOf(AccessDeniedException.class);
  }

  private LeaseSaveResult add(long leaseId, Long personId, PartyRole role, LocalDate validFrom) {
    LeaseSaveResult result =
        changes.addParty(leaseId, version(leaseId), new LeasePartyData(personId, role), validFrom);
    nextCall();
    return result;
  }

  private LeaseSaveResult end(long leaseId, long personId, LocalDate from, LocalDate validTo) {
    LeaseSaveResult result =
        changes.changePartyEnd(leaseId, version(leaseId), personId, from, validTo);
    nextCall();
    return result;
  }

  private void assertRejected(Runnable change, String message) {
    assertThatThrownBy(change::run)
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining(message);
    em.clear(); // the app would have rolled back
  }

  /** Each call runs in its own transaction in the app; start the next one with a fresh context. */
  private void nextCall() {
    em.flush();
    em.clear();
  }

  private long version(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }
}
