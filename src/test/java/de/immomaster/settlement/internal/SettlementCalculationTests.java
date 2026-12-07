package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.costs.InMemoryCostService;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementRunResult;
import de.immomaster.settlement.SettlementStatus;
import de.immomaster.settlement.engine.CostShareKind;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * The calculation run (F-42, F-43) with the real lease and masterdata APIs and the database, on
 * {@code settlement/calculation.sql}; cost data from an {@link InMemoryCostService}, prepayments
 * from a stubbed ledger. Rolled back.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, SettlementCalculationTests.CostData.class})
@Transactional
@Sql("/settlement/calculation.sql")
@WithMockUser(username = "clerk", roles = "CLERK")
class SettlementCalculationTests {

  private static final long LEASE = 9721;
  private static final long HEATING_LEASE = 9722;
  private static final Co2CostSplit CO2 =
      Co2CostSplit.of(
          9706,
          2025,
          Money.of("200.00"),
          new BigDecimal("1666.667"),
          new BigDecimal("33.3333400000"),
          BigDecimal.valueOf(40));

  @TestConfiguration(proxyBeanMethods = false)
  static class CostData {
    @Bean
    @Primary
    CostService costService() {
      return new InMemoryCostService()
          .withDegreeDayTable(
              new DegreeDayTable(
                  2020,
                  List.of(
                          "170", "150", "130", "80", "40", "13.33", "13.33", "13.34", "30", "80",
                          "120", "160")
                      .stream()
                      .map(BigDecimal::new)
                      .toList()))
          .withCostItems(
              item(9751, 9701, AllocationMethod.NHN, false, "1000.00"),
              item(9752, 9703, AllocationMethod.FEST, false, "200.00"),
              item(9753, 9704, AllocationMethod.NHN, true, "166.12"),
              new CostItemSummary(
                  9755,
                  9705,
                  2025,
                  1,
                  "Gartenpflege",
                  1,
                  true,
                  false,
                  "Gartenpflege",
                  null,
                  null,
                  null,
                  "NHN",
                  "NHN",
                  AllocationMethod.NHN,
                  BigDecimal.ONE,
                  0,
                  Money.ZERO))
          .withHeatingCostSplit(heating(9702))
          .withHeatingCostSplit(heating(9704))
          .withHeatingCostSplit(heating(9706))
          .withCo2CostSplit(CO2)
          .withConsumptionReadings(
              new ConsumptionReadingSummary(1, 9702, 2025, "WVZ", 9713, 9732L, BigDecimal.TEN),
              new ConsumptionReadingSummary(2, 9704, 2025, "WVZ", 9715, 9734L, BigDecimal.TEN),
              new ConsumptionReadingSummary(3, 9706, 2025, "WVZ", 9717, 9736L, BigDecimal.TEN));
    }

    private static CostItemSummary item(
        long id, long property, AllocationMethod method, boolean heating, String amount) {
      return new CostItemSummary(
          id,
          property,
          2025,
          1,
          "Kosten " + id,
          1,
          true,
          heating,
          "Kosten " + id,
          null,
          null,
          null,
          method.name(),
          method.name(),
          method,
          BigDecimal.ONE,
          1,
          Money.of(amount));
    }

    private static HeatingCostSplit heating(long property) {
      return HeatingCostSplit.of(
          property,
          2025,
          Money.of("1000.00"),
          Money.ZERO,
          BigDecimal.valueOf(70),
          AllocationMethod.NHN);
    }
  }

  @MockitoBean LedgerService ledger;
  @Autowired SettlementCalculationService calculation;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository partySettlements;
  @Autowired SettlementLineRepository lines;
  @Autowired PeriodResetService reset;
  @Autowired PrecheckService precheck;
  @Autowired EntityManager em;
  @Autowired SettlementResultService results;

  @BeforeEach
  void prepayments() {
    when(ledger.prepaymentsFor(eq(LEASE), any()))
        .thenReturn(
            List.of(
                new PrepaymentSummary(
                    ChargeType.PREPAYMENT_OPERATING, Money.of("960.00"), Money.of("900.00"))));
  }

  private SettlementPeriod open(long propertyId) {
    return periods.saveAndFlush(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025)));
  }

  private SettlementRunResult run(SettlementPeriod period) {
    SettlementRunResult result = calculation.calculate(period.getId(), period.getVersion());
    em.flush();
    em.clear();
    return result;
  }

  @Test
  @DisplayName("F-42, F-43: the run stores the party settlements and sets the period CALCULATED")
  void runStoresResults() {
    SettlementPeriod period = open(9701);

    SettlementRunResult result = run(period);

    assertThat(result.period().status()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(result.period().controlTotalsPassed()).isTrue();
    assertThat(result.problems()).isEmpty();
    assertThat(result.partyCount()).isEqualTo(1);
    PartySettlement party =
        partySettlements.findBySettlementPeriodIdAndLeaseId(period.getId(), LEASE).orElseThrow();
    assertThat(party.getUsagePeriod()).isEqualTo(DateRange.ofYear(2025));
    assertThat(party.getUsageDays()).isEqualTo(365);
    // 1,000 € × 60 × 365 / (100 × 365) = 600.00; the vacant 40 m² are the landlord's
    assertThat(party.getCostShare()).isEqualTo(Money.of("600.00"));
    assertThat(party.getPrepaymentPaid()).isEqualTo(Money.of("900.00"));
    assertThat(party.getPrepaymentDue()).isEqualTo(Money.of("960.00"));
    assertThat(party.getBalance()).isEqualTo(Money.of("300.00"));
    assertThat(lines.findByPartySettlementIdOrderByCostItemIdAsc(party.getId()))
        .singleElement()
        .satisfies(line -> {
          assertThat(line.getLineKind()).isEqualTo(CostShareKind.COST_ITEM);
          assertThat(line.getCostItemId()).isEqualTo(9751L);
          assertThat(line.getKeyCode()).isEqualTo("NHN");
          assertThat(line.getPartyUnits()).isEqualByComparingTo("21900");
          assertThat(line.getTotalUnits()).isEqualByComparingTo("36500");
          assertThat(line.getShareAmount()).isEqualByComparingTo("600");
        });
  }

  @Test
  @DisplayName("F-42: heating parts are stored as lines without cost item (R-07)")
  void heatingLines() {
    SettlementPeriod period = open(9702);

    run(period);

    PartySettlement party =
        partySettlements
            .findBySettlementPeriodIdAndLeaseId(period.getId(), HEATING_LEASE)
            .orElseThrow();
    assertThat(party.getCostShare()).isEqualTo(Money.of("1000.00"));
    assertThat(party.getBalance()).isEqualTo(Money.of("-1000.00"));
    assertThat(lines.findByPartySettlementIdOrderByCostItemIdAsc(party.getId()))
        .extracting(
            SettlementLine::getLineKind, SettlementLine::getCostItemId, SettlementLine::getKeyCode)
        .containsExactlyInAnyOrder(
            tuple(CostShareKind.HEATING_BASE, null, "NHN"),
            tuple(CostShareKind.HEATING_CONSUMPTION, null, "WVZ"));
  }

  @Test
  @DisplayName("R-09: the run stores the CO2 split it used; a reset to OPEN discards it")
  void storesCo2Split() {
    SettlementPeriod period = open(9706);
    assertThat(period.isCo2SplitRecorded()).isFalse();

    run(period);

    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();
    assertThat(calculated.isCo2SplitRecorded()).isTrue();
    assertThat(calculated.getCo2Split())
        .get()
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(CO2);

    reset.costDataChanged(9706, 2025);
    em.flush();
    em.clear();
    SettlementPeriod reopened = periods.findById(period.getId()).orElseThrow();
    assertThat(reopened.isCo2SplitRecorded()).isFalse();
    assertThat(reopened.getCo2Split()).isEmpty();
  }

  @Test
  @DisplayName("R-09: a run without CO2 costs records that there are none")
  void storesMissingCo2Split() {
    SettlementPeriod period = open(9701);

    run(period);

    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();
    assertThat(calculated.isCo2SplitRecorded()).isTrue();
    assertThat(calculated.getCo2Split()).isEmpty();
  }

  @Test
  @DisplayName(
      "R-07, F-46: the run stores the heating split it used, the result service returns it, and a"
          + " reset to OPEN discards it")
  void storesHeatingSplit() {
    SettlementPeriod period = open(9706);
    assertThat(period.isHeatingSplitRecorded()).isFalse();
    assertThat(results.heatingCostSplit(period.getId())).as("OPEN: no results").isEmpty();

    run(period);

    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();
    assertThat(calculated.isHeatingSplitRecorded()).isTrue();
    HeatingCostSplit used =
        HeatingCostSplit.of(
            9706,
            2025,
            Money.of("1000.00"),
            Money.ZERO,
            BigDecimal.valueOf(70),
            AllocationMethod.NHN);
    assertThat(calculated.getHeatingSplit())
        .get()
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(used);
    assertThat(results.heatingCostSplit(period.getId()))
        .get()
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(used);

    reset.costDataChanged(9706, 2025);
    em.flush();
    em.clear();
    SettlementPeriod reopened = periods.findById(period.getId()).orElseThrow();
    assertThat(reopened.isHeatingSplitRecorded()).isFalse();
    assertThat(reopened.getHeatingSplit()).isEmpty();
  }

  @Test
  @DisplayName("R-07: a run without heating costs records that there are none")
  void storesMissingHeatingSplit() {
    SettlementPeriod period = open(9701);

    run(period);

    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();
    assertThat(calculated.isHeatingSplitRecorded()).isTrue();
    assertThat(calculated.getHeatingSplit()).isEmpty();
    assertThat(results.heatingCostSplit(period.getId())).isEmpty();
  }

  @Test
  @DisplayName(
      "R-07, F-44, F-46: overview and report get the stored heating split, which differs from"
          + " today's live one; periods calculated before it was stored get the live one")
  void resultServiceUsesStoredHeatingSplit() {
    SettlementPeriod period = open(9706);
    run(period);
    // as calculated with v = 50 % and AGT; costs (the live split) still answer 70 % and NHN
    em.createNativeQuery(
            "UPDATE settlement_period SET heating_consumption_share = 50,"
                + " heating_base_cost_key = 'AGT' WHERE id = :id")
        .setParameter("id", period.getId())
        .executeUpdate();
    em.clear();

    assertThat(results.heatingCostSplit(period.getId()))
        .get()
        .satisfies(split -> {
          assertThat(split.heatingConsumptionShare()).isEqualByComparingTo("50");
          assertThat(split.baseCostAllocationKey()).isEqualTo(AllocationMethod.AGT);
        });

    // a period calculated before the split was stored
    em.createNativeQuery(
            "UPDATE settlement_period SET heating_split_recorded = FALSE, heating_fuel_costs = NULL,"
                + " heating_ancillary_costs = NULL, heating_consumption_share = NULL,"
                + " heating_base_cost_key = NULL WHERE id = :id")
        .setParameter("id", period.getId())
        .executeUpdate();
    em.clear();

    assertThat(results.heatingCostSplit(period.getId()))
        .get()
        .satisfies(split -> {
          assertThat(split.heatingConsumptionShare()).isEqualByComparingTo("70");
          assertThat(split.baseCostAllocationKey()).isEqualTo(AllocationMethod.NHN);
        });
  }

  @Test
  @DisplayName("F-42: a new run replaces the previous results")
  void rerunReplacesResults() {
    SettlementPeriod period = open(9701);
    run(period);
    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();

    when(ledger.prepaymentsFor(eq(LEASE), any()))
        .thenReturn(
            List.of(
                new PrepaymentSummary(
                    ChargeType.PREPAYMENT_OPERATING, Money.of("960.00"), Money.of("950.00"))));

    SettlementRunResult again = calculation.calculate(calculated.getId(), calculated.getVersion());
    em.flush();
    em.clear();

    assertThat(again.period().status()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()))
        .singleElement()
        .satisfies(p -> {
          assertThat(p.getPrepaymentPaid()).isEqualTo(Money.of("950.00"));
          assertThat(p.getBalance()).isEqualTo(Money.of("350.00"));
        });
    assertThat(lines.findByPeriodId(period.getId())).hasSize(1);
  }

  @Test
  @DisplayName("F-41: the run is refused while the pre-check has an error")
  void precheckErrorRefuses() {
    SettlementPeriod period = open(9703);

    assertThatThrownBy(() -> calculation.calculate(period.getId(), period.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Vorprüfung");
    assertThat(periods.findById(period.getId()).orElseThrow().getStatus())
        .isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "F-41: the run is refused while a warning is unconfirmed, and runs once it is confirmed")
  void unconfirmedWarningRefuses() {
    SettlementPeriod period = open(9705);

    assertThatThrownBy(() -> calculation.calculate(period.getId(), period.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Eine Warnung der Vorprüfung ist noch nicht bestätigt.");

    precheck.confirmWarnings(period.getId(), List.of("INVOICES:none:9755"));
    em.flush();
    SettlementPeriod confirmed = periods.findById(period.getId()).orElseThrow();
    SettlementRunResult result = run(confirmed);

    assertThat(result.period().status()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(result.partyCount()).isEqualTo(1);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("F-42: administrators may run the calculation")
  void adminMayCalculate() {
    assertThat(run(open(9701)).period().status()).isEqualTo(SettlementStatus.CALCULATED);
  }

  @Test
  @DisplayName("F-44, R-13: the run stores totals and control totals for the overview (figure 6)")
  void overviewAfterRun() {
    SettlementPeriod period = open(9701);
    assertThat(results.overview(period.getId())).as("OPEN: not calculated").isEmpty();

    run(period);

    SettlementOverview overview = results.overview(period.getId()).orElseThrow();
    assertThat(overview.tenantCostShare()).isEqualTo(Money.of("600.00"));
    assertThat(overview.prepaymentsPaid()).isEqualTo(Money.of("900.00"));
    assertThat(overview.balance()).isEqualTo(Money.of("300.00"));
    assertThat(overview.vacancyShare()).isEqualByComparingTo("400");
    assertThat(overview.roundingDifference()).isEqualByComparingTo("0");
    assertThat(overview.maxLineDeviation()).isEqualByComparingTo("0");
    assertThat(overview.unitChecksPassed()).isEqualTo(1);
    assertThat(overview.unitChecksTotal()).isEqualTo(1);
    assertThat(overview.shareChecksPassed()).isEqualTo(1);
    assertThat(overview.shareChecksTotal()).isEqualTo(1);
    assertThat(overview.problems()).isEmpty();
    assertThat(overview.parties())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.leaseId()).isEqualTo(LEASE);
          assertThat(p.usageDays()).isEqualTo(365);
          assertThat(p.costShare()).isEqualTo(Money.of("600.00"));
          assertThat(p.prepaymentPaid()).isEqualTo(Money.of("900.00"));
          assertThat(p.balance()).isEqualTo(Money.of("300.00"));
        });

    reset.costDataChanged(9701, 2025);
    em.flush();
    em.clear();
    assertThat(results.overview(period.getId())).as("2.3.3: discarded with the results").isEmpty();
  }

  @Test
  @DisplayName("R-13, UC-10 4b: the overview names the problem that blocks the release")
  void overviewWithProblem() {
    SettlementPeriod period = open(9704);
    run(period);

    assertThat(results.overview(period.getId()).orElseThrow().problems())
        .singleElement()
        .asString()
        .contains("166,12");
  }

  @Test
  @DisplayName("R-13, UC-10 4b: a violated control total is stored; the release stays blocked")
  void problemsBlockRelease() {
    SettlementPeriod period = open(9704);

    SettlementRunResult result = run(period);

    assertThat(result.period().status()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(result.period().controlTotalsPassed()).isFalse();
    assertThat(result.problems()).singleElement().asString().contains("166,12");
    assertThat(periods.findById(period.getId()).orElseThrow().isControlTotalsPassed()).isFalse();
  }

  @Test
  @DisplayName(
      "2.3.3: resetting after a cost data change discards the run's results (the event wiring"
          + " is covered by PeriodResetListenerTests)")
  void costChangeResets() {
    SettlementPeriod period = open(9701);
    run(period);

    reset.costDataChanged(9701, 2025);
    em.flush();
    em.clear();

    assertThat(periods.findById(period.getId()).orElseThrow().getStatus())
        .isEqualTo(SettlementStatus.OPEN);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()))
        .isEmpty();
    assertThat(lines.findByPeriodId(period.getId())).isEmpty();
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    SettlementPeriod period = open(9701);

    assertThatThrownBy(() -> calculation.calculate(period.getId(), period.getVersion() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("F-46: a released period cannot be recalculated")
  void releasedPeriodRefused() {
    SettlementPeriod period = open(9701);
    period.setStatus(SettlementStatus.CALCULATED);
    period.recordControlTotals(true);
    period.markReleased(Instant.parse("2026-03-01T10:00:00Z"), "clerk");
    periods.saveAndFlush(period);

    assertThatThrownBy(() -> calculation.calculate(period.getId(), period.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("freigegeben");
  }

  @Test
  @DisplayName("F-42: unknown period gives a German message")
  void unknownPeriod() {
    assertThatThrownBy(() -> calculation.calculate(999_999L, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Abrechnungsperiode wurde nicht gefunden.");
  }

  @Test
  @WithMockUser(username = "boss", roles = "MANAGEMENT")
  @DisplayName("F-42: only administrators and clerks may run the calculation")
  void managementMayNotCalculate() {
    SettlementPeriod period = open(9701);

    assertThatThrownBy(() -> calculation.calculate(period.getId(), period.getVersion()))
        .isInstanceOf(AccessDeniedException.class);
  }
}
