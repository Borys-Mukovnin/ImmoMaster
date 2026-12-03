package de.immomaster.settlement.internal;

import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementResultService;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link SettlementResultService} on the stored period totals and party settlements. */
@Service
@Transactional(readOnly = true)
class SettlementResultServiceImpl implements SettlementResultService {

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;

  SettlementResultServiceImpl(
      SettlementPeriodRepository periods, PartySettlementRepository partySettlements) {
    this.periods = periods;
    this.partySettlements = partySettlements;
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
}
