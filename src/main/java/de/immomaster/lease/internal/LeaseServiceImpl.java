package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only implementation of {@link LeaseService} on the lease aggregate. */
@Service
@Transactional(readOnly = true)
class LeaseServiceImpl implements LeaseService {

  /** Stands in for an open end in queries; later than any real lease date. */
  private static final LocalDate OPEN_END = LocalDate.of(9999, 12, 31);

  private final EntityManager em;
  private final RentalUnitService rentalUnits;

  LeaseServiceImpl(EntityManager em, RentalUnitService rentalUnits) {
    this.em = em;
    this.rentalUnits = rentalUnits;
  }

  @Override
  public Optional<LeaseSummary> findById(long leaseId) {
    return Optional.ofNullable(em.find(Lease.class, leaseId))
        .map(l -> summaries(List.of(l)).get(0));
  }

  @Override
  public Optional<LeaseSummary> findByLeaseNumber(String leaseNumber) {
    if (leaseNumber == null || leaseNumber.isBlank()) {
      return Optional.empty();
    }
    List<Lease> found =
        em.createQuery(
                "SELECT l FROM Lease l WHERE upper(l.leaseNumber) = upper(:number)", Lease.class)
            .setParameter("number", leaseNumber.strip())
            .getResultList();
    return found.isEmpty() ? Optional.empty() : Optional.of(summaries(found).get(0));
  }

  @Override
  public List<LeaseSummary> activeLeasesIn(DateRange period) {
    Objects.requireNonNull(period, "period");
    List<Lease> found =
        em.createQuery(
                "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.leaseUnits"
                    + " WHERE l.draft = false AND l.startDate <= :end"
                    + " AND (l.endDate IS NULL OR l.endDate >= :start) ORDER BY l.id",
                Lease.class)
            .setParameter("start", period.start())
            .setParameter("end", end(period))
            .getResultList();
    return summaries(found);
  }

  @Override
  public List<LeaseSummary> leasesOfProperty(long propertyId, DateRange period) {
    Objects.requireNonNull(period, "period");
    List<Long> unitIds =
        rentalUnits.findByProperty(propertyId).stream().map(RentalUnitSummary::id).toList();
    if (unitIds.isEmpty()) {
      return List.of();
    }
    List<Lease> found =
        em.createQuery(
                "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.leaseUnits"
                    + " WHERE l.draft = false AND l.startDate <= :end"
                    + " AND (l.endDate IS NULL OR l.endDate >= :start)"
                    + " AND EXISTS (SELECT 1 FROM LeaseUnit lu WHERE lu.lease = l"
                    + "   AND lu.rentalUnitId IN :units AND lu.validFrom <= :end"
                    + "   AND (lu.validTo IS NULL OR lu.validTo >= :start))",
                Lease.class)
            .setParameter("start", period.start())
            .setParameter("end", end(period))
            .setParameter("units", unitIds)
            .getResultList();
    return summaries(found.stream().sorted(Comparator.comparing(Lease::getId)).toList());
  }

  @Override
  public List<MonthlyRentComponent> rentComponentsFor(long leaseId, YearMonth month) {
    Objects.requireNonNull(month, "month");
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null || lease.isDraft()) {
      return List.of();
    }
    Optional<DateRange> inTerm =
        DateRange.ofMonth(month)
            .intersection(new DateRange(lease.getStartDate(), lease.getEndDate()));
    if (inTerm.isEmpty()) {
      return List.of();
    }
    // Two queries instead of one per period and unit: the lease units first, so the components'
    // unit references resolve from the persistence context, then periods with their components.
    lease.getLeaseUnits().size();
    List<ConditionPeriod> periods =
        em.createQuery(
                "SELECT DISTINCT cp FROM ConditionPeriod cp LEFT JOIN FETCH cp.rentComponents"
                    + " WHERE cp.lease = :lease",
                ConditionPeriod.class)
            .setParameter("lease", lease)
            .getResultList();
    List<MonthlyRentComponent> result = new ArrayList<>();
    for (ConditionPeriod period : periods) {
      Optional<DateRange> inPeriod =
          inTerm.get().intersection(new DateRange(period.getValidFrom(), period.getValidTo()));
      if (inPeriod.isEmpty()) {
        continue;
      }
      for (RentComponent component : period.getRentComponents()) {
        LeaseUnit unit = component.getLeaseUnit();
        Optional<DateRange> days =
            unit == null
                ? inPeriod
                : inPeriod
                    .get()
                    .intersection(new DateRange(unit.getValidFrom(), unit.getValidTo()));
        days.ifPresent(d ->
            result.add(
                new MonthlyRentComponent(
                    component.getComponentType(),
                    component.getMonthlyAmount(),
                    unit == null ? null : unit.getId(),
                    d)));
      }
    }
    result.sort(
        Comparator.comparing((MonthlyRentComponent c) -> c.validWithinMonth().start())
            .thenComparing(MonthlyRentComponent::type));
    return List.copyOf(result);
  }

  @Override
  public List<LeasePartySummary> partiesOf(long leaseId) {
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null) {
      return List.of();
    }
    return lease.getParties().stream()
        .map(p ->
            new LeasePartySummary(
                p.getPersonId(), p.getPartyRole(), p.getValidFrom(), p.getValidTo()))
        .sorted(
            Comparator.comparing(LeasePartySummary::validFrom)
                .thenComparing(LeasePartySummary::personId))
        .toList();
  }

  @Override
  public List<LeaseSummary> leasesOfPerson(long personId) {
    List<Lease> found =
        em.createQuery(
                "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.leaseUnits"
                    + " WHERE l.draft = false AND EXISTS (SELECT 1 FROM LeaseParty p"
                    + "   WHERE p.lease = l AND p.personId = :person)",
                Lease.class)
            .setParameter("person", personId)
            .getResultList();
    return summaries(
        found.stream()
            .sorted(
                Comparator.comparing(Lease::getStartDate)
                    .reversed()
                    .thenComparing(Lease::getId, Comparator.reverseOrder()))
            .toList());
  }

  private static LocalDate end(DateRange period) {
    return period.end() == null ? OPEN_END : period.end();
  }

  /** Maps leases to summaries; the properties of all their units are looked up in one call. */
  private List<LeaseSummary> summaries(List<Lease> leases) {
    Map<Lease, Long> firstUnitOf = new HashMap<>();
    for (Lease lease : leases) {
      lease.getLeaseUnits().stream()
          .min(Comparator.comparing(LeaseUnit::getValidFrom).thenComparing(LeaseUnit::getId))
          .ifPresent(u -> firstUnitOf.put(lease, u.getRentalUnitId()));
    }
    Map<Long, Long> propertyOfUnit = propertiesOf(Set.copyOf(firstUnitOf.values()));
    return leases.stream()
        .map(l ->
            new LeaseSummary(
                l.getId(),
                l.getLeaseNumber(),
                l.getLeaseType(),
                propertyOfUnit.get(firstUnitOf.get(l)),
                l.getStartDate(),
                l.getEndDate(),
                l.isDraft()))
        .toList();
  }

  private Map<Long, Long> propertiesOf(Collection<Long> unitIds) {
    if (unitIds.isEmpty()) {
      return new HashMap<>(); // allows get(null) for leases without units
    }
    return rentalUnits.findByIds(unitIds).stream()
        .collect(Collectors.toMap(RentalUnitSummary::id, RentalUnitSummary::propertyId));
  }
}
