package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * The retention queries for the deletion run of former tenants (F-82, E-11, T-24). Statuses are set
 * with SQL, so the test does not depend on how a release happens. Rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class SettlementRetentionQueryTests {

  /** T-24: Mieter11, lease end 30.06.2023. */
  private static final DateRange FORMER_TENANT =
      DateRange.of(LocalDate.of(2020, 1, 1), LocalDate.of(2023, 6, 30));

  @Autowired SettlementService settlement;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  private long propertyId;
  private long otherPropertyId;

  @BeforeEach
  void setUp() {
    propertyId = property("Löschhaus");
    otherPropertyId = property("Nachbarhaus");
  }

  private long property(String name) {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES (?, 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
        Long.class,
        name);
  }

  private void period(long property, int year, SettlementStatus status, String releasedAt) {
    jdbc.update(
        "INSERT INTO settlement_period"
            + " (property_id, year, period_start, period_end, status, released_at)"
            + " VALUES (?, ?, ?, ?, ?, ?)",
        property,
        year,
        LocalDate.of(year, 1, 1),
        LocalDate.of(year, 12, 31),
        status.name(),
        releasedAt == null ? null : Timestamp.from(Instant.parse(releasedAt)));
  }

  @Test
  @DisplayName("E-11/T-24: the latest release of an overlapping period counts, as a Berlin day")
  void lastReleaseDate() {
    period(propertyId, 2022, SettlementStatus.CLOSED, "2023-03-01T09:00:00Z");
    // 22:30 UTC on 10.04. is already 11.04. in Berlin
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T22:30:00Z");
    period(propertyId, 2024, SettlementStatus.RELEASED, "2025-05-01T09:00:00Z");
    period(otherPropertyId, 2023, SettlementStatus.RELEASED, "2026-01-01T09:00:00Z");

    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT))
        .as("2024 does not overlap the lease; the other property does not count")
        .contains(LocalDate.of(2024, 4, 11));
  }

  @Test
  @DisplayName("E-11: the latest release counts, even if it belongs to an older year")
  void latestReleaseOfAnyYear() {
    period(propertyId, 2022, SettlementStatus.RELEASED, "2024-09-15T09:00:00Z");
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");

    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT))
        .contains(LocalDate.of(2024, 9, 15));
  }

  @Test
  @DisplayName(
      "E-11/F-46: a reopened period keeps released_at but does not count until released again")
  void reopenedAndReleasedAgain() {
    period(propertyId, 2022, SettlementStatus.RELEASED, "2023-03-01T09:00:00Z");
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");
    // reopened by the administrator: OPEN, released_at kept (decision 2026-12-03 rule 4)
    jdbc.update(
        "UPDATE settlement_period SET status = 'OPEN' WHERE property_id = ? AND year = 2023",
        propertyId);

    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT))
        .contains(LocalDate.of(2023, 3, 1));
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT)).isTrue();

    jdbc.update(
        "UPDATE settlement_period SET status = 'RELEASED', released_at = ?"
            + " WHERE property_id = ? AND year = 2023",
        Timestamp.from(Instant.parse("2024-10-02T09:00:00Z")),
        propertyId);
    // the periods loaded above are still in the persistence context
    entityManager.clear();

    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT))
        .contains(LocalDate.of(2024, 10, 2));
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT)).isFalse();
  }

  @Test
  @DisplayName("F-82: period boundaries: a lease ending on 31.12. needs only its own year")
  void leaseEndingAtYearEnd() {
    DateRange until2022 = DateRange.of(LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31));
    period(propertyId, 2022, SettlementStatus.RELEASED, "2023-03-01T09:00:00Z");
    period(propertyId, 2023, SettlementStatus.OPEN, null);

    assertThat(settlement.hasOpenPeriod(propertyId, until2022)).isFalse();
    assertThat(settlement.lastReleaseDate(propertyId, until2022))
        .contains(LocalDate.of(2023, 3, 1));
  }

  @Test
  @DisplayName("F-82: a lease that ended before the property's first period stays open (safe side)")
  void leaseBeforeFirstPeriod() {
    DateRange old = DateRange.of(LocalDate.of(2020, 1, 1), LocalDate.of(2021, 6, 30));
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");

    assertThat(settlement.hasOpenPeriod(propertyId, old)).isTrue();
    assertThat(settlement.lastReleaseDate(propertyId, old)).isEmpty();
  }

  @Test
  @DisplayName("E-11: without a released overlapping period there is no release day")
  void noReleaseYet() {
    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT)).isEmpty();
    period(propertyId, 2023, SettlementStatus.CALCULATED, null);
    assertThat(settlement.lastReleaseDate(propertyId, FORMER_TENANT)).isEmpty();
  }

  @Test
  @DisplayName("F-82: a fully settled former tenant has no open period")
  void settledLeaseHasNoOpenPeriod() {
    period(propertyId, 2022, SettlementStatus.CLOSED, "2023-03-01T09:00:00Z");
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");
    period(propertyId, 2024, SettlementStatus.OPEN, null);

    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT))
        .as("the OPEN 2024 period does not overlap the lease")
        .isFalse();
  }

  @Test
  @DisplayName("F-82: open periods stay untouched: an OPEN or CALCULATED overlapping period")
  void unfinishedOverlappingPeriod() {
    period(propertyId, 2022, SettlementStatus.OPEN, null);
    period(propertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT)).isTrue();

    jdbc.update(
        "UPDATE settlement_period SET status = 'CALCULATED' WHERE property_id = ? AND year = 2022",
        propertyId);
    entityManager.clear();
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT)).isTrue();
  }

  @Test
  @DisplayName("F-82: the lease's last year has no period yet, or the lease has not ended")
  void lastYearNotSettledOrLeaseRunning() {
    period(propertyId, 2022, SettlementStatus.RELEASED, "2023-03-01T09:00:00Z");
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT)).as("2023 missing").isTrue();
    assertThat(settlement.hasOpenPeriod(propertyId, DateRange.from(LocalDate.of(2020, 1, 1))))
        .as("running lease")
        .isTrue();
    period(otherPropertyId, 2023, SettlementStatus.RELEASED, "2024-04-10T09:00:00Z");
    assertThat(settlement.hasOpenPeriod(propertyId, FORMER_TENANT))
        .as("another property's period does not settle the lease")
        .isTrue();
  }
}
