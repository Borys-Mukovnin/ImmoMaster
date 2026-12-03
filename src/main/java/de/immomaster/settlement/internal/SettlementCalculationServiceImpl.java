package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.LedgerService;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementRunResult;
import de.immomaster.settlement.SettlementStatus;
import de.immomaster.settlement.engine.AllocationProblem;
import de.immomaster.settlement.engine.EngineLeaseUnit;
import de.immomaster.settlement.engine.LeasePrepayments;
import de.immomaster.settlement.engine.PartyCostLine;
import de.immomaster.settlement.engine.PartySettlementResult;
import de.immomaster.settlement.engine.SettlementCalculation;
import de.immomaster.settlement.engine.SettlementEngine;
import de.immomaster.settlement.engine.SettlementInput;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The calculation run (F-42, F-43). See {@link SettlementCalculationService} for the rules. */
@Service
@Transactional
class SettlementCalculationServiceImpl implements SettlementCalculationService {

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final SettlementLineRepository lines;
  private final PeriodResetService reset;
  private final PrecheckService precheck;
  private final SettlementInputCollector collector;
  private final LedgerService ledger;
  private final SettlementEngine engine = new SettlementEngine();

  SettlementCalculationServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      SettlementLineRepository lines,
      PeriodResetService reset,
      PrecheckService precheck,
      SettlementInputCollector collector,
      LedgerService ledger) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.lines = lines;
    this.reset = reset;
    this.precheck = precheck;
    this.collector = collector;
    this.ledger = ledger;
  }

  @Override
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public SettlementRunResult calculate(long periodId, long expectedVersion) {
    SettlementPeriod period =
        periods
            .findById(periodId)
            .orElseThrow(
                () -> new BusinessException("Die Abrechnungsperiode wurde nicht gefunden."));
    if (period.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "settlement period " + periodId + " was changed meanwhile");
    }
    if (period.getStatus().isLocked()) {
      throw new BusinessException(
          "Die Abrechnungsperiode ist freigegeben und kann nicht neu berechnet werden.");
    }
    precheck.requireCalculable(periodId);
    if (period.getStatus() == SettlementStatus.CALCULATED) {
      reset.resetToOpen(period); // a new run replaces the previous results
      lines.flush(); // deletes first: Hibernate would insert the new rows before deleting the old
    }

    SettlementInput input =
        withPrepayments(
            collector
                .collect(period.getPropertyId(), period.getYear(), period.getPeriod())
                .settlement());
    SettlementCalculation calculation;
    try {
      calculation = engine.settle(input);
    } catch (IllegalArgumentException e) {
      // the pre-check rules these out; reaching here means the data changed in between
      throw new BusinessException(
          "Die Daten der Periode sind unvollständig. Bitte die Vorprüfung erneut ausführen.", e);
    }

    int stored = store(period, calculation);
    PeriodStatusTransitions.change(period, SettlementStatus.CALCULATED);
    period.recordControlTotals(calculation.releaseAllowed());
    periods.saveAndFlush(period);
    return new SettlementRunResult(
        SettlementServiceImpl.toSummary(period),
        stored,
        calculation.allocation().problems().stream().map(AllocationProblem::message).toList());
  }

  /** Adds the prepayments of every lease of the period from the ledger (F-43). */
  private SettlementInput withPrepayments(SettlementInput input) {
    DateRange period = input.period();
    List<LeasePrepayments> prepayments =
        input.leaseUnits().stream()
            .map(EngineLeaseUnit::leaseId)
            .distinct()
            .sorted()
            .map(leaseId -> new LeasePrepayments(leaseId, ledger.prepaymentsFor(leaseId, period)))
            .toList();
    return new SettlementInput(
        input.propertyId(),
        period,
        input.units(),
        input.leaseUnits(),
        input.conditionPeriods(),
        input.costItems(),
        input.heatingCostSplit(),
        input.co2CostSplit(),
        input.consumptionReadings(),
        input.degreeDayTables(),
        prepayments);
  }

  private int store(SettlementPeriod period, SettlementCalculation calculation) {
    int stored = 0;
    for (PartySettlementResult party : calculation.parties()) {
      if (party.usageDays() == 0) {
        // only leases with lease units in the period are collected, so this cannot happen
        throw new IllegalStateException("lease " + party.leaseId() + " has no usage in the period");
      }
      PartySettlement settlement =
          partySettlements.save(
              new PartySettlement(
                  period,
                  party.leaseId(),
                  party.usagePeriod(),
                  Math.toIntExact(party.usageDays()),
                  party.costShare(),
                  party.prepaymentsPaid(),
                  party.prepaymentsDue(),
                  party.balance()));
      for (PartyCostLine line : party.lines()) {
        lines.save(
            new SettlementLine(
                settlement,
                line.kind(),
                line.costItemId(),
                line.keyCode(),
                line.units(),
                line.totalUnits(),
                line.share().amount()));
      }
      stored++;
    }
    return stored;
  }
}
