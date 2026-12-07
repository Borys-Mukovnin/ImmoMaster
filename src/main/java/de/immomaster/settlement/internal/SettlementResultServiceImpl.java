package de.immomaster.settlement.internal;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementStatus;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link SettlementResultService} on the stored period totals and party settlements. */
@Service
@Transactional(readOnly = true)
class SettlementResultServiceImpl implements SettlementResultService {

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final ApplicationEventPublisher events;
  private final CalculatedSplits splits;

  SettlementResultServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      ApplicationEventPublisher events,
      CalculatedSplits splits) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.events = events;
    this.splits = splits;
  }

  @Override
  public Optional<HeatingCostSplit> heatingCostSplit(long periodId) {
    return periods
        .findById(periodId)
        .filter(p -> p.getStatus() != SettlementStatus.OPEN)
        .flatMap(splits::heating);
  }

  @Override
  public Optional<SettlementOverview> overview(long periodId) {
    return periods
        .findById(periodId)
        .filter(p -> p.getCalculationTotals() != null)
        .map(p -> {
          CalculationTotals t = p.getCalculationTotals();
          return new SettlementOverview(
              periodId,
              t.getTenantCostShare(),
              t.getPrepaymentsPaid(),
              t.getBalance(),
              t.getVacancyShare(),
              t.getRoundingDifference(),
              t.getMaxLineDeviation(),
              t.getUnitChecksPassed(),
              t.getUnitChecksTotal(),
              t.getShareChecksPassed(),
              t.getShareChecksTotal(),
              t.getControlProblems(),
              partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
                  .map(s ->
                      new PartyResult(
                          s.getLeaseId(),
                          s.getUsagePeriod(),
                          s.getUsageDays(),
                          s.getCostShare(),
                          s.getPrepaymentPaid(),
                          s.getBalance()))
                  .toList());
        });
  }

  // Not read-only: the audit listener only receives events of a committing transaction.
  @Override
  @Transactional
  public void recordReportExport(long periodId, String actor) {
    SettlementPeriod period = periods.findById(periodId).orElseThrow();
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "SettlementReport", periodId, actor)
            .withDetails(
                Map.of(
                    "propertyId", Long.toString(period.getPropertyId()),
                    "year", Integer.toString(period.getYear()))));
  }
}
