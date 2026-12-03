package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.UsageSegment;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link OccupancyService} on the stored lease units; the rules live in {@link
 * OccupancyCalculator}.
 */
@Service
@Transactional(readOnly = true)
class OccupancyServiceImpl implements OccupancyService {

  /**
   * First key of the advisory lock: "lease occupancy per rental unit" (second key: the unit ID).
   */
  private static final int LOCK_NAMESPACE = 16_001;

  private final EntityManager em;
  private final RentalUnitService rentalUnits;

  OccupancyServiceImpl(EntityManager em, RentalUnitService rentalUnits) {
    this.em = em;
    this.rentalUnits = rentalUnits;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void checkOccupancy(Long leaseId, Collection<PlannedOccupancy> planned) {
    Objects.requireNonNull(planned, "planned");
    if (planned.isEmpty()) {
      return;
    }
    Set<Long> unitIds =
        planned.stream()
            .map(PlannedOccupancy::rentalUnitId)
            .collect(Collectors.toCollection(TreeSet::new));
    // Serialises checks per unit until the caller commits, so two concurrent saves of partial
    // shares can't both pass (the DB exclusion constraint only covers full shares). Ascending
    // order avoids deadlocks between saves touching several units. The key folds the BIGINT ID
    // into an int: two units sharing a key only wait for each other, which is harmless.
    // FlushMode COMMIT: a native query would otherwise flush the caller's pending changes first.
    for (Long unitId : unitIds) {
      em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:namespace, :unit)")
          .setParameter("namespace", LOCK_NAMESPACE)
          .setParameter("unit", Long.hashCode(unitId))
          .setFlushMode(FlushModeType.COMMIT)
          .getSingleResult();
    }
    List<OccupancyCalculator.Holding> stored =
        holdings(unitIds, true, false).stream()
            .filter(h -> leaseId == null || !leaseId.equals(h.leaseId()))
            .toList();
    Map<Long, String> codes =
        rentalUnits.findByIds(unitIds).stream()
            .collect(Collectors.toMap(RentalUnitSummary::id, RentalUnitSummary::code));
    OccupancyCalculator.check(stored, planned, id -> codes.getOrDefault(id, "#" + id));
  }

  @Override
  public List<UsageSegment> usageSegments(Collection<Long> rentalUnitIds, DateRange period) {
    Objects.requireNonNull(period, "period");
    Set<Long> unitIds = new TreeSet<>(rentalUnitIds);
    if (unitIds.isEmpty()) {
      return List.of();
    }
    return OccupancyCalculator.usageSegments(unitIds, holdings(unitIds, false, true), period);
  }

  /**
   * Loads the stored lease units of the rental units. The caller's pending changes are not flushed;
   * rows are selected by their stored state.
   *
   * @param withinLeaseTerm limit each unit to its lease's term (usage); the check counts the stored
   *     validity as is, like the DB exclusion constraint, so both always agree
   */
  private List<OccupancyCalculator.Holding> holdings(
      Set<Long> unitIds, boolean withDrafts, boolean withinLeaseTerm) {
    List<LeaseUnit> leaseUnits =
        em.createQuery(
                "SELECT lu FROM LeaseUnit lu JOIN FETCH lu.lease l"
                    + " WHERE lu.rentalUnitId IN :units"
                    + (withDrafts ? "" : " AND l.draft = false"),
                LeaseUnit.class)
            .setParameter("units", unitIds)
            .setFlushMode(FlushModeType.COMMIT)
            .getResultList();
    List<OccupancyCalculator.Holding> result = new ArrayList<>();
    for (LeaseUnit lu : leaseUnits) {
      Lease lease = lu.getLease();
      DateRange validity = new DateRange(lu.getValidFrom(), lu.getValidTo());
      (withinLeaseTerm
              ? validity.intersection(new DateRange(lease.getStartDate(), lease.getEndDate()))
              : Optional.of(validity))
          .ifPresent(days ->
              result.add(
                  new OccupancyCalculator.Holding(
                      lease.getId(),
                      lu.getId(),
                      lease.getLeaseNumber(),
                      lease.isDraft(),
                      lu.getRentalUnitId(),
                      lu.getShare(),
                      days)));
    }
    return result;
  }
}
