package de.immomaster.admin.internal.deletion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.DeletionTestData;
import de.immomaster.common.error.BusinessException;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-82, E-11, UC-15: detection of former tenants due for anonymization. Mieter11 (T-24) left on
 * 30.06.2023, the 2023 settlement was released on 10.04.2024, so they are due from 10.04.2026. Each
 * test is rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DeletionRunServiceTests {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final LocalDate START = LocalDate.of(2020, 1, 1);
  private static final LocalDate LEASE_END = LocalDate.of(2023, 6, 30);
  private static final LocalDate DUE = LocalDate.of(2026, 4, 10);

  @Autowired DeletionRunRepository runs;
  @Autowired DueTenants dueTenants;
  @Autowired DeletionPostponementRepository postponements;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ScheduledTaskHolder scheduledTasks;

  private DeletionTestData data;
  private long property;
  private long mieter11;
  private long lease;

  @BeforeEach
  void setUp() {
    data = new DeletionTestData(jdbc);
    property = data.property("Löschhaus");
    mieter11 = data.person("Mieter11");
    lease = data.lease(property, "V-DEL-11", START, LEASE_END, mieter11);
    data.period(property, 2023, "RELEASED", "2024-04-10T09:00:00Z");
  }

  private DeletionRunService serviceOn(LocalDate day) {
    return new DeletionRunService(
        runs,
        dueTenants,
        postponements,
        Clock.fixed(day.atTime(4, 0).atZone(BERLIN).toInstant(), BERLIN));
  }

  private int detectOn(LocalDate day) {
    int due = serviceOn(day).detect(DeletionRunService.SYSTEM);
    em.flush();
    em.clear();
    return due;
  }

  private Optional<DeletionRun> openRun() {
    return runs.findFirstByStatusOrderByIdDesc(DeletionRunStatus.PROPOSED);
  }

  private List<DeletionProposal> proposalsOn(LocalDate day) {
    detectOn(day);
    return openRun().map(DeletionRun::getProposals).orElse(List.of());
  }

  @Test
  @DisplayName("T-24: Mieter11 is proposed exactly 24 months after the release, not a day earlier")
  void dueExactly24MonthsAfterRelease() {
    assertThat(detectOn(DUE.minusDays(1))).isZero();
    assertThat(openRun()).as("no candidates, no run").isEmpty();

    assertThat(detectOn(DUE)).isEqualTo(1);
    DeletionRun run = openRun().orElseThrow();
    assertThat(run.getProposals())
        .containsExactly(new DeletionProposal(mieter11, List.of(lease), DUE));
    assertThat(run.getAffectedCount()).as("persons proposed, for the alert").isEqualTo(1);
    assertThat(run.getConfirmedAt()).isNull();
  }

  @Test
  @DisplayName("F-82/E-11: the lease end counts if it is later than the last release")
  void leaseEndAfterRelease() {
    long person = data.person("Spät");
    long property2 = data.property("Nachbarhaus");
    data.lease(property2, "V-DEL-LATE", START, LocalDate.of(2023, 12, 31), person);
    data.period(property2, 2023, "RELEASED", "2023-12-15T09:00:00Z");

    assertThat(proposalsOn(LocalDate.of(2025, 12, 30))).isEmpty();
    assertThat(proposalsOn(LocalDate.of(2025, 12, 31)))
        .extracting(DeletionProposal::personId)
        .containsExactly(person);
  }

  @Test
  @DisplayName("F-82/F-84: the retention period comes from the system parameter")
  void retentionFromParameter() {
    setRetention("30");

    assertThat(proposalsOn(DUE.plusMonths(6).minusDays(1))).isEmpty();
    assertThat(proposalsOn(DUE.plusMonths(6))).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-24", "zwei", ""})
  @DisplayName("F-82: an invalid retention parameter proposes nobody and is reported")
  void invalidParameter(String value) {
    setRetention(value);

    assertThatThrownBy(() -> serviceOn(DUE).detect("admin"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("admin.retention.person-months");
    assertThat(openRun()).isEmpty();
  }

  private void setRetention(String value) {
    jdbc.update(
        "UPDATE system_parameter SET param_value = ?"
            + " WHERE param_key = 'admin.retention.person-months'",
        value);
  }

  @Test
  @DisplayName("F-82: arrears on the account block the proposal until they are paid")
  void arrearsBlock() {
    data.charge(lease, LocalDate.of(2023, 6, 5), "500.00");

    assertThat(proposalsOn(DUE)).isEmpty();

    data.payment(lease, LocalDate.of(2026, 4, 1), "500.00");
    allocateAll();
    assertThat(proposalsOn(DUE)).hasSize(1);
  }

  private void allocateAll() {
    jdbc.update(
        "INSERT INTO payment_allocation (payment_id, charge_id, amount)"
            + " SELECT p.id, c.id, c.amount FROM payment p JOIN charge c USING (lease_id)"
            + " WHERE p.lease_id = ?",
        lease);
  }

  @Test
  @DisplayName("F-82: a remaining credit does not block the deletion, a debit does")
  void creditDoesNotBlock() {
    data.payment(lease, LocalDate.of(2023, 7, 1), "12.50");
    assertThat(proposalsOn(DUE)).hasSize(1);

    data.charge(lease, LocalDate.of(2023, 6, 5), "500.00");
    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82: an open settlement period of the lease blocks the proposal")
  void openPeriodBlocks() {
    data.period(property, 2022, "CALCULATED", null);

    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82: a lease without a released settlement is not due")
  void noReleaseBlocks() {
    jdbc.update("DELETE FROM settlement_period WHERE property_id = ?", property);

    assertThat(proposalsOn(DUE.plusYears(5))).isEmpty();
  }

  @Test
  @DisplayName("F-82: a person with another active lease is not due")
  void activeLeaseBlocks() {
    data.lease(property, "V-DEL-NEW", LocalDate.of(2023, 7, 1), null, mieter11);

    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82: a person with a draft of a new lease is not due")
  void draftLeaseBlocks() {
    long draft = data.lease(property, "V-DEL-DRAFT", LocalDate.of(2026, 5, 1), null, mieter11);
    jdbc.update("UPDATE lease SET draft = TRUE WHERE id = ?", draft);

    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82/E-11: a co-tenant who left a lease that others continue is not due")
  void leftRunningLeaseBlocks() {
    long running = data.lease(property, "V-DEL-RUN", START, null, data.person("Bleibt"), mieter11);
    jdbc.update(
        "UPDATE lease_party SET valid_to = ? WHERE lease_id = ? AND person_id = ?",
        LocalDate.of(2021, 12, 31),
        running,
        mieter11);

    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82: with several ended leases the last one decides, and all must be settled")
  void allLeasesMustBeDue() {
    long second =
        data.lease(
            property, "V-DEL-2", LocalDate.of(2023, 7, 1), LocalDate.of(2024, 3, 31), mieter11);
    assertThat(proposalsOn(DUE)).as("2024 is not settled").isEmpty();

    data.period(property, 2024, "CLOSED", "2025-05-02T09:00:00Z");
    assertThat(proposalsOn(LocalDate.of(2027, 5, 1))).isEmpty();
    assertThat(proposalsOn(LocalDate.of(2027, 5, 2)))
        .containsExactly(
            new DeletionProposal(mieter11, List.of(lease, second), LocalDate.of(2027, 5, 2)));
  }

  @Test
  @DisplayName("F-82: a lease stays out while another party of it is not due yet")
  void sharedLeaseWaitsForLastParty() {
    long partner = data.person("Partner");
    long shared =
        data.lease(property, "V-DEL-BOTH", START, LocalDate.of(2022, 12, 31), mieter11, partner);
    data.lease(property, "V-DEL-PARTNER", LocalDate.of(2023, 1, 1), null, partner);
    data.period(property, 2022, "CLOSED", "2023-04-10T09:00:00Z");

    assertThat(proposalsOn(DUE))
        .as("the partner still rents, so the shared lease is not anonymized")
        .containsExactly(new DeletionProposal(mieter11, List.of(lease), DUE));

    jdbc.update("UPDATE person SET anonymized_on = ? WHERE id = ?", DUE, partner);
    em.clear();
    assertThat(proposalsOn(DUE).getFirst().leaseIds()).containsExactly(lease, shared);
  }

  @Test
  @DisplayName("F-82: an anonymized person is not proposed again")
  void anonymizedPersonIsSkipped() {
    jdbc.update("UPDATE person SET anonymized_on = ? WHERE id = ?", DUE, mieter11);

    assertThat(proposalsOn(DUE)).isEmpty();
  }

  @Test
  @DisplayName("F-82: a new detection replaces the open run; there is never a second one")
  void detectionReplacesOpenRun() {
    detectOn(DUE);
    long runId = openRun().orElseThrow().getId();
    long other = data.person("Mieter12");
    data.lease(property, "V-DEL-12", START, LEASE_END, other);

    detectOn(DUE.plusMonths(1));

    DeletionRun run = openRun().orElseThrow();
    assertThat(run.getId()).isEqualTo(runId);
    assertThat(run.getProposals())
        .extracting(DeletionProposal::personId)
        .containsExactly(mieter11, other);
    assertThat(run.getAffectedCount()).isEqualTo(2);
    assertThat(run.getDetectedAt())
        .isEqualTo(DUE.plusMonths(1).atTime(4, 0).atZone(BERLIN).toInstant());
    assertThat(runs.count()).isEqualTo(1);
  }

  @Test
  @DisplayName("F-82: an open run is closed when nobody is due any more; decided runs stay")
  void obsoleteRunIsCancelled() {
    detectOn(DUE);
    data.charge(lease, LocalDate.of(2023, 6, 5), "500.00");

    assertThat(detectOn(DUE.plusMonths(1))).isZero();

    assertThat(openRun()).isEmpty();
    assertThat(serviceOn(DUE).history())
        .singleElement()
        .satisfies(run -> {
          assertThat(run.getStatus()).isEqualTo(DeletionRunStatus.CANCELLED);
          assertThat(run.getConfirmedBy()).isNull();
          assertThat(run.getAffectedCount()).as("nobody was anonymized").isZero();
          assertThat(run.getProposals()).hasSize(1);
        });

    jdbc.update("DELETE FROM charge WHERE lease_id = ?", lease);
    detectOn(DUE.plusMonths(2));
    assertThat(runs.count()).as("a new run next to the closed one").isEqualTo(2);
  }

  @Test
  @DisplayName("F-82/3.7: the stored list holds IDs and the due date only, no names")
  void storesNoPersonalData() {
    detectOn(DUE);

    String json = jdbc.queryForObject("SELECT details::text FROM deletion_run", String.class);
    assertThat(json)
        .contains("\"personId\": " + mieter11, "\"leaseIds\": [" + lease + "]", "2026-04-10")
        .doesNotContain("Mieter11", "V-DEL-11");
  }

  @Test
  @DisplayName("F-82/UC-15: the detection is scheduled monthly on the 1st at 04:00")
  void isScheduledMonthly() {
    assertThat(scheduledTasks.getScheduledTasks())
        .map(ScheduledTask::getTask)
        .filteredOn(CronTask.class::isInstance)
        .map(task -> ((CronTask) task).getExpression())
        .contains("0 0 4 1 * *");
  }
}
