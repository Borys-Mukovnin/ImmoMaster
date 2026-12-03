package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.UsageSegment;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link OccupancyService} on the stored lease units; the rules live in {@link
 * OccupancyCalculator}.
 */
@Service
@Transactional(readOnly = true)
class OccupancyServiceImpl implements OccupancyService {

  private final EntityManager em;
  private final RentalUnitService rentalUnits;

  OccupancyServiceImpl(EntityManager em, RentalUnitService rentalUnits) {
    this.em = em;
    this.rentalUnits = rentalUnits;
  }

  @Override
  public void checkOccupancy(Long leaseId, Collection<PlannedOccupancy> planned) {
    Objects.requireNonNull(planned, "planned");
    if (planned.isEmpty()) {
      return;
    }
    Set<Long> unitIds =
        planned.stream().map(PlannedOccupancy::rentalUnitId).collect(Collectors.toSet());
    List<OccupancyCalculator.Holding> stored =
        holdings(unitIds, true).stream()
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
    return OccupancyCalculator.usageSegments(unitIds, holdings(unitIds, false), period);
  }

  /**
   * Loads the lease units of the rental units, each limited to its lease's term (a terminated lease
   * ends its units with it).
   */
  private List<OccupancyCalculator.Holding> holdings(Set<Long> unitIds, boolean withDrafts) {
    List<LeaseUnit> leaseUnits =
        em.createQuery(
                "SELECT lu FROM LeaseUnit lu JOIN FETCH lu.lease l"
                    + " WHERE lu.rentalUnitId IN :units"
                    + (withDrafts ? "" : " AND l.draft = false"),
                LeaseUnit.class)
            .setParameter("units", unitIds)
            .getResultList();
    List<OccupancyCalculator.Holding> result = new ArrayList<>();
    for (LeaseUnit lu : leaseUnits) {
      Lease lease = lu.getLease();
      new DateRange(lu.getValidFrom(), lu.getValidTo())
          .intersection(new DateRange(lease.getStartDate(), lease.getEndDate()))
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
