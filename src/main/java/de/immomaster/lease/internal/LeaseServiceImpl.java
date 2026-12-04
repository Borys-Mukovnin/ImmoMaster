package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.ConditionChangeReason;
import de.immomaster.lease.ConditionPeriodDetails;
import de.immomaster.lease.ConditionPeriodSummary;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseUnitDetails;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.lease.RentComponentType;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitType;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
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
        .map(l -> summaries(List.of(l), rentalUnits).get(0));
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
    return found.isEmpty() ? Optional.empty() : Optional.of(summaries(found, rentalUnits).get(0));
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
    return summaries(found, rentalUnits);
  }

  @Override
  public List<LeaseSummary> leasesOfProperty(long propertyId, DateRange period) {
    Objects.requireNonNull(period, "period");
    return summaries(leaseEntitiesOfProperty(unitIdsOf(propertyId), period), rentalUnits);
  }

  @Override
  public List<LeaseDetails> leaseDetailsOfProperty(long propertyId, DateRange period) {
    Objects.requireNonNull(period, "period");
    List<Long> unitIds = unitIdsOf(propertyId);
    List<Lease> leases = leaseEntitiesOfProperty(unitIds, period);
    if (leases.isEmpty()) {
      return List.of();
    }
    // One query per part for all leases instead of one per lease.
    Map<Long, List<ConditionPeriod>> periodsOf =
        em
            .createQuery(
                "SELECT cp FROM ConditionPeriod cp WHERE cp.lease IN :leases",
                ConditionPeriod.class)
            .setParameter("leases", leases)
            .getResultList()
            .stream()
            .collect(Collectors.groupingBy(cp -> cp.getLease().getId()));
    Map<Long, List<LeaseParty>> partiesOf =
        em
            .createQuery("SELECT p FROM LeaseParty p WHERE p.lease IN :leases", LeaseParty.class)
            .setParameter("leases", leases)
            .getResultList()
            .stream()
            .collect(Collectors.groupingBy(p -> p.getLease().getId()));
    List<LeaseSummary> summaries = summaries(leases, rentalUnits);
    List<LeaseDetails> result = new ArrayList<>(leases.size());
    for (int i = 0; i < leases.size(); i++) {
      Lease lease = leases.get(i);
      DateRange term = new DateRange(lease.getStartDate(), lease.getEndDate());
      List<LeaseUnitSummary> units =
          lease.getLeaseUnits().stream()
              .filter(u -> unitIds.contains(u.getRentalUnitId()))
              .flatMap(u ->
                  inTermAndPeriod(u.getValidFrom(), u.getValidTo(), term, period).stream()
                      .map(active ->
                          new LeaseUnitSummary(
                              u.getId(), lease.getId(), u.getRentalUnitId(), u.getShare(), active)))
              .sorted(
                  Comparator.comparing((LeaseUnitSummary u) -> u.active().start())
                      .thenComparing(LeaseUnitSummary::leaseUnitId))
              .toList();
      List<ConditionPeriodSummary> periods =
          periodsOf.getOrDefault(lease.getId(), List.of()).stream()
              .flatMap(cp ->
                  inTermAndPeriod(cp.getValidFrom(), cp.getValidTo(), term, period).stream()
                      .map(valid ->
                          new ConditionPeriodSummary(
                              cp.getId(), lease.getId(), valid, cp.getHouseholdSize())))
              .sorted(
                  Comparator.comparing((ConditionPeriodSummary cp) -> cp.valid().start())
                      .thenComparing(ConditionPeriodSummary::conditionPeriodId))
              .toList();
      result.add(
          new LeaseDetails(
              summaries.get(i),
              units,
              periods,
              partySummaries(partiesOf.getOrDefault(lease.getId(), List.of()))));
    }
    return result;
  }

  @Override
  public List<LeaseUnitDetails> leaseUnitsOfProperty(long propertyId, DateRange period) {
    return leaseDetailsOfProperty(propertyId, period).stream()
        .flatMap(d ->
            d.leaseUnits().stream()
                .map(
                    u -> new LeaseUnitDetails(u, d.lease().leaseNumber(), propertyId, d.parties())))
        .sorted(
            Comparator.comparing((LeaseUnitDetails u) -> u.leaseUnit().rentalUnitId())
                .thenComparing(u -> u.leaseUnit().active().start())
                .thenComparing(u -> u.leaseUnit().leaseUnitId()))
        .toList();
  }

  @Override
  public Optional<LeaseUnitDetails> findLeaseUnit(long leaseUnitId) {
    LeaseUnit unit = em.find(LeaseUnit.class, leaseUnitId);
    if (unit == null || unit.getLease().isDraft()) {
      return Optional.empty();
    }
    Lease lease = unit.getLease();
    Optional<DateRange> active =
        new DateRange(unit.getValidFrom(), unit.getValidTo())
            .intersection(new DateRange(lease.getStartDate(), lease.getEndDate()));
    Optional<Long> propertyId =
        rentalUnits.findById(unit.getRentalUnitId()).map(RentalUnitSummary::propertyId);
    if (active.isEmpty() || propertyId.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new LeaseUnitDetails(
            new LeaseUnitSummary(
                unit.getId(), lease.getId(), unit.getRentalUnitId(), unit.getShare(), active.get()),
            lease.getLeaseNumber(),
            propertyId.get(),
            partySummaries(lease.getParties())));
  }

  /**
   * Limits a validity to the lease term; empty if that does not intersect the period. The result is
   * not cut to the period, so consumers see the real start and end.
   */
  private static Optional<DateRange> inTermAndPeriod(
      LocalDate validFrom, LocalDate validTo, DateRange term, DateRange period) {
    return new DateRange(validFrom, validTo)
        .intersection(term)
        .filter(inTerm -> inTerm.overlaps(period));
  }

  @Override
  public List<Long> rentalUnitIdsOf(long leaseId, LocalDate date) {
    Objects.requireNonNull(date, "date");
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null || lease.isDraft()) {
      return List.of();
    }
    DateRange term = new DateRange(lease.getStartDate(), lease.getEndDate());
    record Held(long rentalUnitId, DateRange active) {}
    List<Held> held =
        lease.getLeaseUnits().stream()
            .flatMap(u ->
                new DateRange(u.getValidFrom(), u.getValidTo())
                    .intersection(term).stream()
                        .map(active -> new Held(u.getRentalUnitId(), active)))
            .toList();
    if (held.isEmpty()) {
      return List.of();
    }
    // The day to show: the date itself if a unit is in force then, else the last day with a unit
    // before it (a gap or an ended lease), else the first day with one.
    List<DateRange> actives = held.stream().map(Held::active).toList();
    LocalDate day =
        actives.stream().anyMatch(a -> a.contains(date))
            ? date
            : actives.stream()
                .map(DateRange::end)
                .filter(end -> end != null && end.isBefore(date))
                .max(Comparator.naturalOrder())
                .orElseGet(() ->
                    actives.stream()
                        .map(DateRange::start)
                        .min(Comparator.naturalOrder())
                        .orElseThrow());
    return held.stream()
        .filter(h -> h.active().contains(day))
        .map(Held::rentalUnitId)
        .distinct()
        .sorted()
        .toList();
  }

  private List<Long> unitIdsOf(long propertyId) {
    return rentalUnits.findByProperty(propertyId).stream().map(RentalUnitSummary::id).toList();
  }

  /** Leases (not drafts) running in the period that hold one of the units then; by lease ID. */
  private List<Lease> leaseEntitiesOfProperty(List<Long> unitIds, DateRange period) {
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
    return found.stream().sorted(Comparator.comparing(Lease::getId)).toList();
  }

  @Override
  public List<ConditionPeriodDetails> conditionHistory(long leaseId) {
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null) {
      return List.of();
    }
    // Same two-query pattern as rentComponentsFor: units first, then periods with components.
    List<LeaseUnit> units = lease.getLeaseUnits();
    Map<Long, BigDecimal> livingAreas = new HashMap<>();
    rentalUnits
        .findByIds(units.stream().map(LeaseUnit::getRentalUnitId).toList())
        .forEach(u -> {
          // Rent per m² of living space: apartments only (garages, parking spaces have none).
          if (u.unitType() == UnitType.APARTMENT && u.livingArea() != null) {
            livingAreas.put(u.id(), u.livingArea());
          }
        });
    List<ConditionPeriod> periods =
        em.createQuery(
                "SELECT DISTINCT cp FROM ConditionPeriod cp LEFT JOIN FETCH cp.rentComponents"
                    + " WHERE cp.lease = :lease",
                ConditionPeriod.class)
            .setParameter("lease", lease)
            .getResultList();
    return periods.stream()
        .sorted(Comparator.comparing(ConditionPeriod::getValidFrom))
        .map(p -> details(p, units, livingAreas))
        .toList();
  }

  private static ConditionPeriodDetails details(
      ConditionPeriod period, List<LeaseUnit> units, Map<Long, BigDecimal> livingAreas) {
    DateRange valid = new DateRange(period.getValidFrom(), period.getValidTo());
    Money baseRent = Money.ZERO;
    Map<Long, Money> additionalRents = new HashMap<>();
    Map<RentComponentType, Money> prepayments = new EnumMap<>(RentComponentType.class);
    Money unassignedAdditionalRent = Money.ZERO;
    for (RentComponent component : period.getRentComponents()) {
      RentComponentType type = component.getComponentType();
      Money amount = component.getMonthlyAmount();
      if (type == RentComponentType.BASE_RENT) {
        baseRent = baseRent.plus(amount);
      } else if (type == RentComponentType.ADDITIONAL_RENT) {
        // The column allows NULL; such a row still counts towards the gross rent.
        LeaseUnit unit = component.getLeaseUnit();
        if (unit == null) {
          unassignedAdditionalRent = unassignedAdditionalRent.plus(amount);
        } else {
          additionalRents.merge(unit.getId(), amount, Money::plus);
        }
      } else {
        prepayments.merge(type, amount, Money::plus);
      }
    }
    Money totalPrepayment = Money.sum(prepayments.values());
    Money grossRent =
        baseRent
            .plus(Money.sum(additionalRents.values()))
            .plus(unassignedAdditionalRent)
            .plus(totalPrepayment);
    BigDecimal area =
        units.stream()
            .filter(u -> valid.overlaps(new DateRange(u.getValidFrom(), u.getValidTo())))
            .map(u -> livingAreas.get(u.getRentalUnitId()))
            .filter(Objects::nonNull)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal perSquareMeter =
        area.signum() == 0 ? null : baseRent.amount().divide(area, 2, RoundingMode.HALF_UP);
    return new ConditionPeriodDetails(
        period.getId(),
        valid,
        reasonOf(period.getChangeReason()),
        period.getHouseholdSize(),
        baseRent,
        additionalRents,
        prepayments,
        totalPrepayment,
        grossRent,
        perSquareMeter);
  }

  /** The first period of a lease has no change reason; unknown stored values count as "other". */
  private static ConditionChangeReason reasonOf(String stored) {
    if (stored == null || LeaseWriteServiceImpl.NEW_LEASE.equals(stored)) {
      return null;
    }
    try {
      return ConditionChangeReason.valueOf(stored);
    } catch (IllegalArgumentException e) {
      return ConditionChangeReason.OTHER;
    }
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
    return lease == null ? List.of() : partySummaries(lease.getParties());
  }

  private static List<LeasePartySummary> partySummaries(Collection<LeaseParty> parties) {
    return parties.stream()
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
            .toList(),
        rentalUnits);
  }

  private static LocalDate end(DateRange period) {
    return period.end() == null ? OPEN_END : period.end();
  }

  /**
   * Maps leases to summaries; the properties of all their units are looked up in one call. Also
   * used by {@link LeaseAnonymizationServiceImpl}, hence static and package-private.
   */
  static List<LeaseSummary> summaries(List<Lease> leases, RentalUnitService rentalUnits) {
    Map<Lease, Long> firstUnitOf = new HashMap<>();
    for (Lease lease : leases) {
      lease.getLeaseUnits().stream()
          .min(Comparator.comparing(LeaseUnit::getValidFrom).thenComparing(LeaseUnit::getId))
          .ifPresent(u -> firstUnitOf.put(lease, u.getRentalUnitId()));
    }
    Map<Long, Long> propertyOfUnit = propertiesOf(Set.copyOf(firstUnitOf.values()), rentalUnits);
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

  private static Map<Long, Long> propertiesOf(
      Collection<Long> unitIds, RentalUnitService rentalUnits) {
    if (unitIds.isEmpty()) {
      return new HashMap<>(); // allows get(null) for leases without units
    }
    return rentalUnits.findByIds(unitIds).stream()
        .collect(Collectors.toMap(RentalUnitSummary::id, RentalUnitSummary::propertyId));
  }
}
