package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.PrepaymentSummary;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cost share, prepayments and balance per party and the totals (R-11, R-12, R-15, E-02).
 * Package-private helper of {@link SettlementEngine}.
 */
final class PartyBalancer {

  private static final int RATE_SCALE = 10;

  private final SettlementInput input;
  private final SettlementResult result;
  private final CostAllocation allocation;

  PartyBalancer(SettlementInput input, SettlementResult result, CostAllocation allocation) {
    this.input = input;
    this.result = result;
    this.allocation = allocation;
  }

  SettlementCalculation settle() {
    List<PartySettlementResult> parties = new ArrayList<>();
    for (long leaseId : parties()) {
      parties.add(party(leaseId));
    }
    return new SettlementCalculation(result, allocation, parties, totals(parties));
  }

  /** Leases with usage in the period, and leases with prepayments (their VZ_IST is credited). */
  private TreeSet<Long> parties() {
    TreeSet<Long> leases = new TreeSet<>();
    result.segments().stream().filter(s -> !s.isVacancy()).forEach(s -> leases.add(s.leaseId()));
    input.prepayments().forEach(p -> leases.add(p.leaseId()));
    return leases;
  }

  private PartySettlementResult party(long leaseId) {
    List<PartyCostLine> lines = new ArrayList<>();
    for (CostShareLine line : allocation.lines()) {
      line.partyShares().stream()
          .filter(s -> s.leaseId() == leaseId)
          .findFirst()
          .ifPresent(s ->
              lines.add(
                  new PartyCostLine(
                      line.kind(),
                      line.costItemId(),
                      line.name(),
                      line.keyCode(),
                      line.amount(),
                      line.totalUnits(),
                      s.units(),
                      s.share())));
    }
    Money unrounded = Money.sum(lines.stream().map(PartyCostLine::share).toList());
    Money costShare = unrounded.rounded();
    Money linesRounded = Money.sum(lines.stream().map(l -> l.share().rounded()).toList());

    List<PrepaymentSummary> prepayments =
        input.prepayments().stream()
            .filter(p -> p.leaseId() == leaseId)
            .flatMap(p -> p.prepayments().stream())
            .toList();
    Money paid = Money.sum(prepayments.stream().map(PrepaymentSummary::paid).toList());
    Money due = Money.sum(prepayments.stream().map(PrepaymentSummary::due).toList());

    long usageDays = result.usageDays(leaseId);
    return new PartySettlementResult(
        leaseId,
        usagePeriod(leaseId),
        usageDays,
        lines,
        unrounded,
        costShare,
        costShare.minus(linesRounded),
        prepayments,
        paid,
        due,
        paid.minus(costShare),
        effectiveMonthlyPrepayment(costShare, usageDays));
  }

  private DateRange usagePeriod(long leaseId) {
    List<UsageSegment> segments = result.segmentsOf(leaseId);
    if (segments.isEmpty()) {
      return null;
    }
    LocalDate from =
        segments.stream().map(s -> s.range().start()).min(Comparator.naturalOrder()).orElseThrow();
    LocalDate to =
        segments.stream().map(s -> s.range().end()).max(Comparator.naturalOrder()).orElseThrow();
    return DateRange.of(from, to);
  }

  /** R-15: cost share / usage days × Tage_P / 12. */
  private Money effectiveMonthlyPrepayment(Money costShare, long usageDays) {
    if (usageDays == 0) {
      return Money.ZERO;
    }
    // multiply first, then divide once, to keep the intermediate precision (R-12)
    return costShare.times(result.periodDays()).dividedBy(usageDays * 12);
  }

  private SettlementTotals totals(List<PartySettlementResult> parties) {
    Money allocated = Money.sum(allocation.lines().stream().map(CostShareLine::amount).toList());
    Money tenantCostShare =
        Money.sum(parties.stream().map(PartySettlementResult::costShareUnrounded).toList())
            .rounded();
    Money partiesRounded =
        Money.sum(parties.stream().map(PartySettlementResult::costShare).toList());
    Money paid = Money.sum(parties.stream().map(PartySettlementResult::prepaymentsPaid).toList());
    Money due = Money.sum(parties.stream().map(PartySettlementResult::prepaymentsDue).toList());
    return new SettlementTotals(
        allocated,
        tenantCostShare,
        allocation.vacancyShare(),
        allocation.co2LandlordShare(),
        paid,
        due,
        paid.minus(tenantCostShare),
        partiesRounded.minus(tenantCostShare),
        vacancyRate());
  }

  /** R-15: Σ (area × vacancy days) / Σ (area × Tage_P); a partly free unit counts by its share. */
  private BigDecimal vacancyRate() {
    Map<Long, EngineUnit> units =
        input.units().stream()
            .collect(Collectors.toMap(EngineUnit::rentalUnitId, Function.identity()));
    BigDecimal vacant = BigDecimal.ZERO;
    for (UsageSegment segment : result.vacancySegments()) {
      vacant =
          vacant.add(
              unit(units, segment.rentalUnitId())
                  .livingArea()
                  .multiply(segment.share())
                  .multiply(BigDecimal.valueOf(segment.days())));
    }
    BigDecimal total =
        input.units().stream()
            .map(EngineUnit::livingArea)
            .reduce(BigDecimal.ZERO, BigDecimal::add)
            .multiply(BigDecimal.valueOf(result.periodDays()));
    if (total.signum() == 0) {
      return BigDecimal.ZERO;
    }
    return vacant.divide(total, RATE_SCALE, RoundingMode.HALF_UP);
  }

  private static EngineUnit unit(Map<Long, EngineUnit> units, long rentalUnitId) {
    EngineUnit unit = units.get(rentalUnitId);
    if (unit == null) {
      throw new IllegalStateException("vacancy segment of unknown rental unit " + rentalUnitId);
    }
    return unit;
  }
}
