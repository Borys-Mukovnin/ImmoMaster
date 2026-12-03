package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.OccupancyLease;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.lease.UnitStatus;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Derives the occupancy overview rows (F-03) from already loaded data; no database access. */
final class OccupancyOverviewBuilder {

  /** All days: the lease history has no lower bound. */
  static final DateRange ALL_TIME = DateRange.from(LocalDate.of(1900, 1, 1));

  private OccupancyOverviewBuilder() {}

  /**
   * Builds one row per rental unit.
   *
   * @param units the rental units of the property
   * @param leases the leases of the property over all time (not drafts)
   * @param personNames display names by person ID
   * @param terminations the day the termination was received, by lease ID (only terminated leases)
   * @param referenceDate the reference date
   * @return ordered by unit code
   */
  static List<UnitOccupancy> build(
      List<RentalUnitSummary> units,
      List<LeaseDetails> leases,
      Map<Long, String> personNames,
      Map<Long, LocalDate> terminations,
      LocalDate referenceDate) {
    return units.stream()
        .map(unit -> row(unit, leases, personNames, terminations, referenceDate))
        .sorted(Comparator.comparing(UnitOccupancy::code, String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  private static UnitOccupancy row(
      RentalUnitSummary unit,
      List<LeaseDetails> leases,
      Map<Long, String> personNames,
      Map<Long, LocalDate> terminations,
      LocalDate referenceDate) {
    List<OccupancyLease> history = new ArrayList<>();
    List<OccupancyLease> current = new ArrayList<>();
    for (LeaseDetails lease : leases) {
      for (LeaseUnitSummary leaseUnit : lease.leaseUnits()) {
        if (leaseUnit.rentalUnitId() != unit.id()) {
          continue;
        }
        history.add(entry(lease, leaseUnit, personNames, terminations, null));
        if (leaseUnit.active().contains(referenceDate)) {
          current.add(entry(lease, leaseUnit, personNames, terminations, referenceDate));
        }
      }
    }
    history.sort(
        Comparator.comparing((OccupancyLease l) -> l.period().start())
            .thenComparingLong(OccupancyLease::leaseId));
    current.sort(Comparator.comparingLong(OccupancyLease::leaseId));

    BigDecimal occupied =
        current.stream().map(OccupancyLease::share).reduce(BigDecimal.ZERO, BigDecimal::add);
    String blockReason =
        unit.blocks().stream()
            .filter(block -> block.covers(referenceDate))
            .map(UnitBlockSummary::reason)
            .findFirst()
            .orElse(null);
    return new UnitOccupancy(
        unit.id(),
        unit.code(),
        unit.unitType(),
        unit.location(),
        unit.livingArea(),
        status(unit, current, referenceDate),
        occupied,
        current,
        history,
        blockReason);
  }

  private static OccupancyLease entry(
      LeaseDetails lease,
      LeaseUnitSummary leaseUnit,
      Map<Long, String> personNames,
      Map<Long, LocalDate> terminations,
      LocalDate tenantsOn) {
    return new OccupancyLease(
        lease.lease().id(),
        lease.lease().leaseNumber(),
        leaseUnit.share(),
        leaseUnit.active(),
        lease.lease().endDate(),
        terminations.get(lease.lease().id()),
        tenants(lease.parties(), personNames, tenantsOn));
  }

  /**
   * The status at the reference date (2.3.3). A lease holding the unit wins over a block, so the
   * overview never hides a tenant. Terminated only if every holding lease's termination was
   * received by the reference date.
   */
  static UnitStatus status(
      RentalUnitSummary unit, List<OccupancyLease> current, LocalDate referenceDate) {
    if (!current.isEmpty()) {
      return current.stream().allMatch(lease -> terminated(lease, referenceDate))
          ? UnitStatus.TERMINATED
          : UnitStatus.RENTED;
    }
    if (!unit.isRentableOn(referenceDate) || unit.isBlockedOn(referenceDate)) {
      return UnitStatus.BLOCKED;
    }
    return UnitStatus.VACANT;
  }

  private static boolean terminated(OccupancyLease lease, LocalDate referenceDate) {
    return lease.terminationReceivedOn() != null
        && !lease.terminationReceivedOn().isAfter(referenceDate)
        && lease.leaseEnd() != null;
  }

  /**
   * The tenant names, main tenants first. With a reference date only the parties valid then;
   * otherwise (history) all parties of the lease.
   */
  private static List<String> tenants(
      List<LeasePartySummary> parties, Map<Long, String> personNames, LocalDate referenceDate) {
    return parties.stream()
        .filter(p -> referenceDate == null || p.validity().contains(referenceDate))
        .sorted(
            Comparator.comparing((LeasePartySummary p) -> p.role() != PartyRole.MAIN_TENANT)
                .thenComparing(LeasePartySummary::validFrom)
                .thenComparingLong(LeasePartySummary::personId))
        .map(p -> personNames.getOrDefault(p.personId(), "Person " + p.personId()))
        .distinct()
        .toList();
  }
}
