package de.immomaster.lease.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.OccupancyLease;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.lease.UnitStatus;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockSummary;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Status derivation of the occupancy overview (F-03, E-10, spec 2.3.3) on plain data. */
class OccupancyOverviewBuilderTest {

  private static final LocalDate REF = LocalDate.of(2026, 3, 1);
  private static final Map<Long, String> NAMES = Map.of(1L, "Anna Muster", 2L, "Ben Beispiel");

  /** Leases 100–109 got their termination on 15.01.2026, lease 110 only on 10.04.2026. */
  private static final Map<Long, LocalDate> TERMINATIONS = terminations();

  private static Map<Long, LocalDate> terminations() {
    Map<Long, LocalDate> map = new java.util.HashMap<>();
    for (long id = 100; id < 110; id++) {
      map.put(id, LocalDate.of(2026, 1, 15));
    }
    map.put(110L, LocalDate.of(2026, 4, 10));
    return Map.copyOf(map);
  }

  @Test
  @DisplayName("F-03: a unit held by an open-ended lease is rented, with its current tenant")
  void rented() {
    UnitOccupancy row =
        single(unit(10, null, null), lease(100, "V-1", d(2025, 1, 1), null, 10, BigDecimal.ONE));

    assertThat(row.status()).isEqualTo(UnitStatus.RENTED);
    assertThat(row.occupiedShare()).isEqualByComparingTo("1");
    assertThat(row.current())
        .singleElement()
        .extracting(OccupancyLease::tenants)
        .isEqualTo(List.of("Anna Muster"));
  }

  @Test
  @DisplayName("F-03: a lease with an end on or after the reference date makes the unit terminated")
  void terminated() {
    assertThat(
            single(unit(10, null, null), lease(100, "V-1", d(2025, 1, 1), REF, 10, BigDecimal.ONE))
                .status())
        .isEqualTo(UnitStatus.TERMINATED);
  }

  @Test
  @DisplayName("F-03, E-10: a unit without a lease at the reference date is vacant")
  void vacantAfterLeaseEnded() {
    UnitOccupancy row =
        single(
            unit(10, null, null),
            lease(100, "V-1", d(2025, 1, 1), d(2026, 2, 28), 10, BigDecimal.ONE));

    assertThat(row.status()).isEqualTo(UnitStatus.VACANT);
    assertThat(row.occupiedShare()).isZero();
    assertThat(row.current()).isEmpty();
    assertThat(row.history()).extracting(OccupancyLease::leaseNumber).containsExactly("V-1");
    assertThat(row.history().getFirst().tenants()).containsExactly("Anna Muster");
  }

  @Test
  @DisplayName(
      "F-03: a unit block at the reference date makes a free unit blocked, with its reason")
  void blockedByBlock() {
    RentalUnitSummary unit =
        new RentalUnitSummary(
            10L,
            1L,
            "EG_L",
            UnitType.APARTMENT,
            null,
            null,
            null,
            null,
            List.of(
                new UnitBlockSummary(DateRange.of(d(2026, 2, 1), d(2026, 4, 30)), "Sanierung")));

    UnitOccupancy row = single(unit);
    assertThat(row.status()).isEqualTo(UnitStatus.BLOCKED);
    assertThat(row.blockReason()).isEqualTo("Sanierung");
  }

  @Test
  @DisplayName("F-03: outside rentable from/until a free unit is blocked")
  void blockedOutsideRentable() {
    assertThat(single(unit(10, d(2026, 4, 1), null)).status()).isEqualTo(UnitStatus.BLOCKED);
    assertThat(single(unit(10, null, d(2026, 2, 28))).status()).isEqualTo(UnitStatus.BLOCKED);
    assertThat(single(unit(10, d(2026, 3, 1), d(2026, 3, 1))).status())
        .isEqualTo(UnitStatus.VACANT);
  }

  @Test
  @DisplayName("F-03: a lease holding a blocked unit wins, so no tenant is hidden")
  void leaseWinsOverBlock() {
    assertThat(
            single(
                    unit(10, d(2027, 1, 1), null),
                    lease(100, "V-1", d(2025, 1, 1), null, 10, BigDecimal.ONE))
                .status())
        .isEqualTo(UnitStatus.RENTED);
  }

  @Test
  @DisplayName("F-03, T-15: shares add up; rented while one open-ended lease holds a share")
  void partialShares() {
    UnitOccupancy row =
        single(
            unit(10, null, null),
            lease(100, "V-1", d(2025, 1, 1), d(2026, 6, 30), 10, new BigDecimal("0.5")),
            lease(101, "V-2", d(2025, 1, 1), null, 10, new BigDecimal("0.25")));

    assertThat(row.status()).isEqualTo(UnitStatus.RENTED);
    assertThat(row.occupiedShare()).isEqualByComparingTo("0.75");
    assertThat(row.current()).extracting(OccupancyLease::leaseNumber).containsExactly("V-1", "V-2");
  }

  @Test
  @DisplayName("F-03: the history lists all lease units of the unit, oldest first, other units not")
  void history() {
    UnitOccupancy row =
        single(
            unit(10, null, null),
            lease(102, "V-3", d(2026, 1, 1), null, 10, BigDecimal.ONE),
            lease(100, "V-1", d(2020, 1, 1), d(2022, 12, 31), 10, BigDecimal.ONE),
            lease(101, "V-2", d(2023, 1, 1), null, 11, BigDecimal.ONE));

    assertThat(row.history()).extracting(OccupancyLease::leaseNumber).containsExactly("V-1", "V-3");
  }

  @Test
  @DisplayName("F-03: current tenants are those valid at the reference date, main tenant first")
  void currentTenants() {
    LeaseSummary summary =
        new LeaseSummary(100, "V-1", LeaseType.RESIDENTIAL, 1L, d(2025, 1, 1), null, false);
    LeaseDetails details =
        new LeaseDetails(
            summary,
            List.of(new LeaseUnitSummary(1000, 100, 10, BigDecimal.ONE, summary.term())),
            List.of(),
            List.of(
                new LeasePartySummary(2L, PartyRole.CO_TENANT, d(2025, 1, 1), null),
                new LeasePartySummary(1L, PartyRole.MAIN_TENANT, d(2025, 1, 1), null),
                new LeasePartySummary(3L, PartyRole.CO_TENANT, d(2025, 1, 1), d(2025, 12, 31))));

    UnitOccupancy row =
        OccupancyOverviewBuilder.build(
                List.of(unit(10, null, null)), List.of(details), NAMES, TERMINATIONS, REF)
            .getFirst();
    assertThat(row.current().getFirst().tenants()).containsExactly("Anna Muster", "Ben Beispiel");
    assertThat(row.history().getFirst().tenants())
        .containsExactly("Anna Muster", "Ben Beispiel", "Person 3");
  }

  @Test
  @DisplayName("F-03, 2.3.3: a fixed-term lease without a termination is rented, not terminated")
  void fixedTermWithoutTermination() {
    assertThat(
            single(
                    unit(10, null, null),
                    lease(200, "V-F", d(2025, 1, 1), d(2026, 12, 31), 10, BigDecimal.ONE))
                .status())
        .isEqualTo(UnitStatus.RENTED);
  }

  @Test
  @DisplayName("F-03, 2.3.3: before the termination is received the unit is still rented")
  void terminationReceivedLater() {
    LeaseDetails lease = lease(110, "V-T", d(2025, 1, 1), d(2026, 6, 30), 10, BigDecimal.ONE);
    assertThat(single(unit(10, null, null), lease).status()).isEqualTo(UnitStatus.RENTED);
    assertThat(
            OccupancyOverviewBuilder.build(
                    List.of(unit(10, null, null)),
                    List.of(lease),
                    NAMES,
                    TERMINATIONS,
                    d(2026, 4, 10))
                .getFirst()
                .status())
        .isEqualTo(UnitStatus.TERMINATED);
  }

  @Test
  @DisplayName(
      "F-03: terminated on the last day of the lease, vacant the day after (31.12./01.01.)")
  void yearBoundary() {
    LeaseDetails lease = lease(100, "V-1", d(2020, 1, 1), d(2026, 12, 31), 10, BigDecimal.ONE);
    List<RentalUnitSummary> units = List.of(unit(10, null, null));
    assertThat(
            OccupancyOverviewBuilder.build(
                    units, List.of(lease), NAMES, TERMINATIONS, d(2026, 12, 31))
                .getFirst()
                .status())
        .isEqualTo(UnitStatus.TERMINATED);
    assertThat(
            OccupancyOverviewBuilder.build(
                    units, List.of(lease), NAMES, TERMINATIONS, d(2027, 1, 1))
                .getFirst()
                .status())
        .isEqualTo(UnitStatus.VACANT);
  }

  @Test
  @DisplayName("F-03, E-10: a lease starting after the reference date leaves the unit vacant")
  void futureLease() {
    UnitOccupancy row =
        single(unit(10, null, null), lease(201, "V-N", d(2026, 4, 1), null, 10, BigDecimal.ONE));
    assertThat(row.status()).isEqualTo(UnitStatus.VACANT);
    assertThat(row.history()).extracting(OccupancyLease::leaseNumber).containsExactly("V-N");
  }

  @Test
  @DisplayName(
      "F-03: rows are sorted by unit code; search matches code, lease number and (former) tenant")
  void orderAndSearch() {
    List<UnitOccupancy> rows =
        OccupancyOverviewBuilder.build(
            List.of(unitCode(11, "OG_R"), unitCode(10, "eg_l")),
            List.of(lease(100, "V-2019-001", d(2025, 1, 1), null, 11, BigDecimal.ONE)),
            NAMES,
            TERMINATIONS,
            REF);

    assertThat(rows).extracting(UnitOccupancy::code).containsExactly("eg_l", "OG_R");
    assertThat(rows)
        .filteredOn(r -> r.matches("EG_"))
        .extracting(UnitOccupancy::code)
        .containsExactly("eg_l");
    assertThat(rows)
        .filteredOn(r -> r.matches("muster"))
        .extracting(UnitOccupancy::code)
        .containsExactly("OG_R");
    assertThat(rows)
        .filteredOn(r -> r.matches("2019"))
        .extracting(UnitOccupancy::code)
        .containsExactly("OG_R");
    assertThat(rows).filteredOn(r -> r.matches(" ")).hasSize(2);

    List<UnitOccupancy> former =
        OccupancyOverviewBuilder.build(
            List.of(unitCode(10, "C_FREE")),
            List.of(lease(100, "V-0", d(2020, 1, 1), d(2025, 12, 31), 10, BigDecimal.ONE)),
            NAMES,
            TERMINATIONS,
            REF);
    assertThat(former.getFirst().status()).isEqualTo(UnitStatus.VACANT);
    assertThat(former.getFirst().matches("anna")).isTrue();
  }

  private static UnitOccupancy single(RentalUnitSummary unit, LeaseDetails... leases) {
    return OccupancyOverviewBuilder.build(List.of(unit), List.of(leases), NAMES, TERMINATIONS, REF)
        .getFirst();
  }

  private static RentalUnitSummary unit(long id, LocalDate rentableFrom, LocalDate rentableUntil) {
    return new RentalUnitSummary(
        id, 1L, "U" + id, UnitType.APARTMENT, null, null, rentableFrom, rentableUntil, List.of());
  }

  private static RentalUnitSummary unitCode(long id, String code) {
    return new RentalUnitSummary(
        id, 1L, code, UnitType.APARTMENT, null, null, null, null, List.of());
  }

  /** A lease with one lease unit over its whole term and main tenant person 1. */
  private static LeaseDetails lease(
      long id, String number, LocalDate start, LocalDate end, long rentalUnitId, BigDecimal share) {
    LeaseSummary summary =
        new LeaseSummary(id, number, LeaseType.RESIDENTIAL, 1L, start, end, false);
    return new LeaseDetails(
        summary,
        List.of(new LeaseUnitSummary(id * 10, id, rentalUnitId, share, summary.term())),
        List.of(),
        List.of(new LeasePartySummary(1L, PartyRole.MAIN_TENANT, start, end)));
  }

  private static LocalDate d(int year, int month, int day) {
    return LocalDate.of(year, month, day);
  }
}
