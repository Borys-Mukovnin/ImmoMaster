package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.lease.internal.Lease;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** {@link OccupancyService} on the stored lease units of {@code lease/occupancy-service.sql}. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/occupancy-service.sql")
class OccupancyServiceIntegrationTests {

  private static final long EG_L = 8911;
  private static final long GARAGE_L = 8912;
  private static final long OG_R = 8913;
  private static final long SP_1 = 8914;
  private static final long LEASE_014 = 8931;
  private static final long LEASE_DRAFT = 8934;
  private static final BigDecimal FULL = BigDecimal.ONE;
  private static final BigDecimal HALF = new BigDecimal("0.5");

  @Autowired OccupancyService occupancy;
  @Autowired EntityManager em;
  @Autowired JdbcTemplate jdbc;

  private static LocalDate d(int year, int month, int day) {
    return LocalDate.of(year, month, day);
  }

  @Test
  @DisplayName("F-16/UC-04 7a: a stored lease blocks the unit with the hint naming it")
  void storedLeaseBlocks() {
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 12, 1))))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessage(
            "Einheit EG_L ist vom 01.08.2025 bis unbefristet durch Vertrag V-O-014 belegt.");
  }

  @Test
  @DisplayName("F-16: the lease being changed does not conflict with its own stored units")
  void ownLeaseIgnored() {
    assertThatCode(() ->
            occupancy.checkOccupancy(
                LEASE_014,
                List.of(new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 7, 1))))))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("T-15: a second 0.5 on Garage L is accepted, a full share is rejected")
  void t15GarageShares() {
    assertThatCode(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(GARAGE_L, HALF, DateRange.ofYear(2025)))))
        .doesNotThrowAnyException();
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(GARAGE_L, FULL, DateRange.ofYear(2025)))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("durch Vertrag V-O-HALF (Anteil 0,5)");
  }

  @Test
  @DisplayName(
      "F-16: the check counts the stored unit validity like the DB constraint; usage ends with"
          + " the lease")
  void storedValidityCountsInCheckLeaseTermInUsage() {
    // V-O-TERM ended on 31.05.2025, but its lease unit was stored open-ended. The DB exclusion
    // constraint would reject a new full share from 01.06., so the check must reject it too.
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(OG_R, FULL, DateRange.from(d(2025, 6, 1))))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessage(
            "Einheit OG_R ist vom 01.01.2025 bis unbefristet durch Vertrag V-O-TERM belegt.");

    assertThat(occupancy.usageSegments(List.of(OG_R), DateRange.ofYear(2025)))
        .extracting(UsageSegment::period, UsageSegment::isVacant)
        .containsExactly(
            tuple(DateRange.of(d(2025, 1, 1), d(2025, 5, 31)), false),
            tuple(DateRange.of(d(2025, 6, 1), d(2025, 12, 31)), true));
  }

  @Test
  @DisplayName("F-16: drafts reserve their unit in the check but are not usage (E-10)")
  void draftsReserveButAreNotUsage() {
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(SP_1, FULL, DateRange.ofYear(2026)))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("durch Vertragsentwurf V-O-DRAFT");

    assertThat(occupancy.usageSegments(List.of(SP_1), DateRange.ofYear(2025)))
        .extracting(UsageSegment::period, UsageSegment::isVacant)
        .containsExactly(tuple(DateRange.ofYear(2025), true));
  }

  @Test
  @DisplayName("F-16: the check does not flush the caller's pending changes")
  void checkDoesNotFlush() {
    em.find(Lease.class, LEASE_DRAFT).finishDraft();

    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null, List.of(new PlannedOccupancy(SP_1, FULL, DateRange.ofYear(2026)))))
        .isInstanceOf(OccupancyConflictException.class);
    assertThat(
            jdbc.queryForObject("SELECT draft FROM lease WHERE id = ?", Boolean.class, LEASE_DRAFT))
        .isTrue();
  }

  @Test
  @DisplayName("F-16: the DB exclusion constraint still rejects overlapping full shares")
  void dbConstraintRejectsOverlappingFullShares() {
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (?, ?, 1, ?)",
        LEASE_DRAFT,
        EG_L,
        d(2026, 1, 1));

    assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("ex_lease_unit_full_share_overlap");
  }

  @Test
  @DisplayName("F-16: a conflict across the year boundary is found on 31.12./01.01.")
  void yearBoundaryConflict() {
    // V-O-HALF holds 0.5 of Garage_L open-ended; 0.6 from 31.12.2025 overlaps it.
    assertThatThrownBy(() ->
            occupancy.checkOccupancy(
                null,
                List.of(
                    new PlannedOccupancy(
                        GARAGE_L,
                        new BigDecimal("0.6"),
                        DateRange.of(d(2025, 12, 31), d(2026, 1, 1))))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("V-O-HALF");
  }

  @Test
  @DisplayName("E-10: usage segments per unit cover the period, vacancy derived")
  void usageSegments() {
    assertThat(occupancy.usageSegments(List.of(OG_R, EG_L), DateRange.ofYear(2025)))
        .extracting(UsageSegment::rentalUnitId, UsageSegment::period, UsageSegment::isVacant)
        .containsExactly(
            tuple(EG_L, DateRange.of(d(2025, 1, 1), d(2025, 7, 31)), true),
            tuple(EG_L, DateRange.of(d(2025, 8, 1), d(2025, 12, 31)), false),
            tuple(OG_R, DateRange.of(d(2025, 1, 1), d(2025, 5, 31)), false),
            tuple(OG_R, DateRange.of(d(2025, 6, 1), d(2025, 12, 31)), true));
    assertThat(occupancy.usageSegments(List.of(), DateRange.ofYear(2025))).isEmpty();
  }
}
