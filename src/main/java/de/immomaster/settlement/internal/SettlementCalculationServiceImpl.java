package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.LedgerService;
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
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The calculation run (F-42, F-43). See {@link SettlementCalculationService} for the rules. */
@Service
@Transactional
class SettlementCalculationServiceImpl implements SettlementCalculationService {

  private static final Logger LOG = LoggerFactory.getLogger(SettlementCalculationServiceImpl.class);

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final SettlementLineRepository lines;
  private final PeriodResetService reset;
  private final SettlementInputCollector collector;
  private final LedgerService ledger;
  private final CalculationLock lock;
  private final EntityManager entityManager;
  // stateless, so this separate instance behaves exactly like PrecheckServiceImpl's
  private final Precheck precheck = new Precheck();
  private final SettlementEngine engine = new SettlementEngine();

  SettlementCalculationServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      SettlementLineRepository lines,
      PeriodResetService reset,
      SettlementInputCollector collector,
      LedgerService ledger,
      CalculationLock lock,
      EntityManager entityManager) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.lines = lines;
    this.reset = reset;
    this.collector = collector;
    this.ledger = ledger;
    this.lock = lock;
    this.entityManager = entityManager;
  }

  @Override
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public SettlementRunResult calculate(long periodId, long expectedVersion) {
    // first, before anything is read: an input change committed during the run waits for it
    lock.forCalculation();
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
    // the pre-check (F-41) and the run use the same collected input, so it is read only once
    SettlementInputCollector.CollectedInput collected =
        collector.collect(period.getPropertyId(), period.getYear(), period.getPeriod());
    precheck.requireNoBlockers(precheck.result(period, collected));
    ResultBatching.forCurrentTransaction(entityManager);
    if (period.getStatus() == SettlementStatus.CALCULATED) {
      reset.resetToOpen(period); // a new run replaces the previous results
    }

    SettlementInput input = withPrepayments(collected.settlement());
    SettlementCalculation calculation;
    try {
      calculation = engine.settle(input);
    } catch (IllegalArgumentException e) {
      // the pre-check rules these out; reaching here means the data changed in between
      LOG.warn("Engine rejected the input of settlement period {}", periodId, e);
      throw new BusinessException(
          "Die Daten der Periode sind unvollständig. Bitte die Vorprüfung erneut ausführen.", e);
    }

    PeriodStatusTransitions.change(period, SettlementStatus.CALCULATED);
    // Flush the version-checked period update before the new rows: a concurrent run then fails on
    // optimistic locking (F-85), not on uq_party_settlement. The deletes of a previous run are
    // already flushed by resetToOpen (a concurrent run fails there, also on optimistic locking).
    periods.saveAndFlush(period);
    int stored = store(period, calculation);
    List<String> problems =
        calculation.allocation().problems().stream().map(AllocationProblem::message).toList();
    period.recordControlTotals(calculation.releaseAllowed());
    period.recordCalculationTotals(CalculationTotals.of(calculation, problems));
    period.recordCo2Split(input.co2CostSplit());
    period.recordHeatingSplit(input.heatingCostSplit());
    periods.saveAndFlush(period);
    return new SettlementRunResult(SettlementServiceImpl.toSummary(period), stored, problems);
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

  /**
   * Stores the party settlements first and their lines after them, so the audit rows of each table
   * are written in long JDBC batches at commit (NF-22).
   */
  private int store(SettlementPeriod period, SettlementCalculation calculation) {
    List<Stored> stored = new ArrayList<>();
    for (PartySettlementResult party : calculation.parties()) {
      if (party.usageDays() == 0) {
        // Only leases with lease units in the period are collected, so every party has usage. A
        // party without usage has no cost share; with paid prepayments it would need a credit
        // that party_settlement cannot hold (usage days ≥ 1), so the run stops instead.
        if (party.prepaymentsPaid().isZero()) {
          continue;
        }
        throw new BusinessException(
            "Ein Mietvertrag hat Vorauszahlungen, aber keine Nutzung im Abrechnungszeitraum. Bitte"
                + " die Vertragspositionen prüfen.");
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
      stored.add(new Stored(settlement, party));
    }
    for (Stored s : stored) {
      for (PartyCostLine line : s.result().lines()) {
        lines.save(
            new SettlementLine(
                s.settlement(),
                line.kind(),
                line.costItemId(),
                line.keyCode(),
                line.units(),
                line.totalUnits(),
                line.share().amount()));
      }
    }
    return stored.size();
  }

  /** A stored party settlement with the engine result its lines come from. */
  private record Stored(PartySettlement settlement, PartySettlementResult result) {}
}
