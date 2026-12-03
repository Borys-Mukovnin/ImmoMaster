package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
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

/** {@link TerminationService} on {@code lease/termination.sql}. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/termination.sql")
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class TerminationServiceIntegrationTests {

  private static final long PROPERTY = 7901;
  private static final long W1 = 7911;
  private static final long OPEN_SINCE_2019 = 7931;
  private static final long FIXED_2026 = 7932;
  private static final long DRAFT = 7933;
  private static final long FOLLOW_UP = 7934;
  private static final long GARAGE = 7935;
  private static final LocalDate RECEIVED = LocalDate.of(2027, 4, 5);
  private static final LocalDate END = LocalDate.of(2027, 7, 31);

  @Autowired TerminationService terminations;
  @Autowired OccupancyService occupancy;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @PersistenceContext EntityManager em;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long version(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  private LeaseSaveResult terminate(long leaseId, TerminationData data) {
    LeaseSaveResult result = terminations.terminate(leaseId, version(leaseId), data);
    jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
    em.flush();
    em.clear();
    return result;
  }

  private static TerminationData byTenant(LocalDate endDate) {
    return new TerminationData(RECEIVED, TerminatingParty.TENANT, endDate);
  }

  private List<LocalDate> validTo(String table) {
    return jdbc.queryForList(
        "SELECT valid_to FROM " + table + " WHERE lease_id = ? ORDER BY valid_from",
        LocalDate.class,
        OPEN_SINCE_2019);
  }

  @Test
  @DisplayName("F-13: the proposal for a tenant's termination received 05.04.2027 is 31.07.2027")
  void proposal() {
    TerminationProposal proposal =
        terminations.proposeEndDate(OPEN_SINCE_2019, RECEIVED, TerminatingParty.TENANT);

    assertThat(proposal.endDate()).isEqualTo(END);
    assertThat(proposal.thirdWorkingDay()).isEqualTo(LocalDate.of(2027, 4, 3));
  }

  @Test
  @DisplayName("F-13: landlord's notice after 8 years +6 months; none for a garage lease")
  void landlordProposal() {
    LocalDate received = LocalDate.of(2027, 3, 2);

    assertThat(
            terminations
                .proposeEndDate(OPEN_SINCE_2019, received, TerminatingParty.LANDLORD)
                .endDate())
        .isEqualTo(LocalDate.of(2027, 11, 30));
    assertThat(terminations.proposeEndDate(GARAGE, received, TerminatingParty.LANDLORD).endDate())
        .isEqualTo(LocalDate.of(2027, 5, 31));
  }

  @Test
  @DisplayName(
      "F-13: termination stores receipt, party and end; units, parties, conditions end too")
  void terminateStoresAndEndsParts() {
    LeaseSaveResult result = terminate(OPEN_SINCE_2019, byTenant(END));

    assertThat(result.lease().endDate()).isEqualTo(END);
    assertThat(result.warnings())
        .as("received after today")
        .singleElement()
        .asString()
        .contains("bleibt der Vertrag");
    assertThat(terminations.terminationOf(OPEN_SINCE_2019))
        .contains(new TerminationData(RECEIVED, TerminatingParty.TENANT, END));
    assertThat(validTo("lease_unit")).containsExactly(END);
    assertThat(validTo("lease_party")).containsExactly(END);
    assertThat(validTo("condition_period")).containsExactly(LocalDate.of(2027, 5, 31), END);
  }

  @Test
  @DisplayName(
      "F-13, 2.3.3: status active before the receipt, terminated until the end, then ended")
  void status() {
    terminate(OPEN_SINCE_2019, byTenant(END));

    assertThat(terminations.statusOf(OPEN_SINCE_2019, LocalDate.of(2027, 4, 4)))
        .contains(LeaseStatus.ACTIVE);
    assertThat(terminations.statusOf(OPEN_SINCE_2019, END)).contains(LeaseStatus.TERMINATED);
    assertThat(terminations.statusOf(OPEN_SINCE_2019, END.plusDays(1))).contains(LeaseStatus.ENDED);
    assertThat(terminations.statusOf(DRAFT, END)).contains(LeaseStatus.DRAFT);
    assertThat(terminations.statusOf(FOLLOW_UP, LocalDate.of(2026, 6, 1)))
        .contains(LeaseStatus.FUTURE);
    assertThat(terminations.statusOf(9_999_999, END)).isEmpty();
  }

  @Test
  @DisplayName("F-13, F-03: after the end the unit is vacant")
  void unitFreeAfterEnd() {
    terminate(OPEN_SINCE_2019, byTenant(END));

    List<UsageSegment> segments =
        occupancy.usageSegments(
            List.of(W1), DateRange.of(LocalDate.of(2027, 7, 1), LocalDate.of(2027, 12, 31)));
    assertThat(segments).hasSize(2);
    assertThat(segments.get(0).period().end()).isEqualTo(END);
    assertThat(segments.get(0).occupants()).hasSize(1);
    assertThat(segments.get(1).period().start()).isEqualTo(END.plusDays(1));
    assertThat(segments.get(1).occupants()).isEmpty();
  }

  @Test
  @DisplayName(
      "F-13: publishes LeaseTerminatedEvent and LeaseChangedEvent from the day after the end")
  void events() {
    terminate(OPEN_SINCE_2019, byTenant(END));

    assertThat(events.stream(LeaseTerminatedEvent.class))
        .containsExactly(
            new LeaseTerminatedEvent(
                OPEN_SINCE_2019, PROPERTY, TerminatingParty.TENANT, RECEIVED, END));
    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(OPEN_SINCE_2019, PROPERTY, END.plusDays(1)));
  }

  @Test
  @DisplayName("F-13: the end may be overridden; before the statutory end it gives a warning")
  void overrideWithWarning() {
    LocalDate earlier = LocalDate.of(2027, 6, 30);

    LeaseSaveResult result = terminate(OPEN_SINCE_2019, byTenant(earlier));

    assertThat(result.lease().endDate()).isEqualTo(earlier);
    assertThat(result.warnings()).first().asString().contains("31.07.2027");
  }

  @Test
  @DisplayName("F-13: a correction moves the parts that ended with the lease")
  void correctionMovesParts() {
    terminate(OPEN_SINCE_2019, byTenant(END));
    LocalDate later = LocalDate.of(2027, 9, 30);

    terminate(OPEN_SINCE_2019, byTenant(later));

    assertThat(validTo("lease_unit")).containsExactly(later);
    assertThat(validTo("lease_party")).containsExactly(later);
    assertThat(events.stream(LeaseChangedEvent.class))
        .last()
        .isEqualTo(new LeaseChangedEvent(OPEN_SINCE_2019, PROPERTY, END.plusDays(1)));
  }

  @Test
  @DisplayName("F-13: saving the same termination again is rejected, no second event")
  void unchanged() {
    terminate(OPEN_SINCE_2019, byTenant(END));

    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(END)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("unverändert");
    assertThat(events.stream(LeaseTerminatedEvent.class)).hasSize(1);
  }

  @Test
  @DisplayName("F-13: a receipt in the past gives no warning")
  void pastReceipt() {
    LeaseSaveResult result =
        terminate(
            GARAGE,
            new TerminationData(
                LocalDate.of(2026, 3, 4), TerminatingParty.TENANT, LocalDate.of(2026, 5, 31)));

    assertThat(result.warnings()).isEmpty();
  }

  @Test
  @DisplayName("F-13: end before start, before the receipt or before a later part is rejected")
  void invalidEnd() {
    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(LocalDate.of(2018, 12, 31))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Vertragsbeginn");
    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(LocalDate.of(2027, 4, 4))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Zugang");
    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(LocalDate.of(2027, 5, 15))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("01.06.2027");
    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, new TerminationData(RECEIVED, null, END)))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("F-13, F-16: a later end must not overlap the next lease of the unit")
  void laterEndChecksOccupancy() {
    assertThatThrownBy(() ->
            terminate(
                FIXED_2026,
                new TerminationData(
                    LocalDate.of(2026, 10, 1), TerminatingParty.TENANT, LocalDate.of(2027, 1, 31))))
        .isInstanceOf(OccupancyConflictException.class);
  }

  @Test
  @DisplayName("F-13, BR-08: no change of days in a released settlement period")
  void settlementLock() {
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);

    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(END)))
        .isInstanceOf(SettlementPeriodLockedException.class);
    verify(lock).isLocked(PROPERTY, DateRange.from(END.plusDays(1)));
  }

  @Test
  @DisplayName("F-13, F-85: drafts and stale versions are rejected")
  void draftAndStaleVersion() {
    assertThatThrownBy(() -> terminate(DRAFT, byTenant(END)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Entwurf");
    long stale = version(OPEN_SINCE_2019) - 1;
    assertThatThrownBy(() -> terminations.terminate(OPEN_SINCE_2019, stale, byTenant(END)))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-13: management may not record a termination")
  void managementIsReadOnly() {
    assertThatThrownBy(() -> terminate(OPEN_SINCE_2019, byTenant(END)))
        .isInstanceOf(AccessDeniedException.class);
  }
}
