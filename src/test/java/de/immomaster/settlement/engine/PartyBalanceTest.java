package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Cost share, prepayments, balance and key figures per party and the totals (R-11, R-12, R-15,
 * E-02, F-43), on synthetic data that can be checked by hand.
 *
 * <p>2025 (365 days). Unit 1, 60 m²: lease L1 all year, 2 persons. Unit 2, 40 m²: vacant until
 * 30.06., then lease L2 from 01.07. (184 days), 1 person. Grundsteuer 1,000 € by NHN: G = 60 × 365
 * + 40 × 365 = 36,500 → L1 600.00, L2 201.6438…, vacancy 198.3561…. Müll 100 € by PNZ: G = 730 +
 * 184 = 914 → L1 79.8687…, L2 20.1312…. L1 pays 900 of 960 €, L2 150 of 300 €.
 */
class PartyBalanceTest {

  private static final long L1 = 1;
  private static final long L2 = 2;
  private static final long L3 = 3;
  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);

  private final SettlementEngine engine = new SettlementEngine();

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  private static Money m(String amount) {
    return Money.of(amount);
  }

  private static CostItemSummary item(
      long id, String name, AllocationMethod method, String amount) {
    return new CostItemSummary(
        id,
        1,
        2025,
        10 + id,
        name,
        null,
        true,
        false,
        name,
        null,
        null,
        null,
        method.name(),
        method.name(),
        method,
        BigDecimal.ONE,
        1,
        m(amount));
  }

  private static PrepaymentSummary prepayment(ChargeType type, String due, String paid) {
    return new PrepaymentSummary(type, m(due), m(paid));
  }

  private static List<CostItemSummary> items() {
    return List.of(
        item(1, "Grundsteuer", AllocationMethod.NHN, "1000.00"),
        item(2, "Müllabfuhr", AllocationMethod.PNZ, "100.00"));
  }

  private static List<LeasePrepayments> prepayments() {
    return List.of(
        new LeasePrepayments(
            L1,
            List.of(
                prepayment(ChargeType.PREPAYMENT_OPERATING, "720.00", "720.00"),
                prepayment(ChargeType.PREPAYMENT_HEATING, "240.00", "180.00"))),
        new LeasePrepayments(
            L2, List.of(prepayment(ChargeType.PREPAYMENT_OPERATING, "300.00", "150.00"))));
  }

  private static SettlementInput input(
      List<CostItemSummary> items,
      HeatingCostSplit heating,
      List<ConsumptionReadingSummary> readings,
      List<LeasePrepayments> prepayments) {
    return new SettlementInput(
        1,
        YEAR_2025,
        List.of(
            EngineUnit.of(1, UnitType.APARTMENT, new BigDecimal("60")),
            EngineUnit.of(2, UnitType.APARTMENT, new BigDecimal("40"))),
        List.of(
            new EngineLeaseUnit(11, L1, 1, BigDecimal.ONE, DateRange.from(d("2020-01-01"))),
            new EngineLeaseUnit(12, L2, 2, BigDecimal.ONE, DateRange.from(d("2025-07-01")))),
        List.of(
            new EngineConditionPeriod(L1, DateRange.from(d("2020-01-01")), 2),
            new EngineConditionPeriod(L2, DateRange.from(d("2025-07-01")), 1)),
        items,
        heating,
        null,
        readings,
        List.of(),
        prepayments);
  }

  private SettlementCalculation settle() {
    return engine.settle(input(items(), null, List.of(), prepayments()));
  }

  @Test
  @DisplayName("R-12: cost share = Σ unrounded shares, rounded HALF_UP to cents")
  void costShareIsRoundedSum() {
    SettlementCalculation calc = settle();
    PartySettlementResult l1 = calc.party(L1).orElseThrow();
    PartySettlementResult l2 = calc.party(L2).orElseThrow();

    assertThat(l1.costShareUnrounded().amount())
        .isEqualByComparingTo(
            new BigDecimal("600")
                .add(
                    new BigDecimal("100")
                        .multiply(new BigDecimal("730"))
                        .divide(new BigDecimal("914"), 10, java.math.RoundingMode.HALF_UP)));
    assertThat(l1.costShare()).isEqualTo(m("679.87"));
    assertThat(l2.costShare()).isEqualTo(m("221.78"));
    assertThat(l2.costShare().amount().scale()).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "R-12: a rounding difference between the rounded lines and the cost share is reported")
  void roundingDifferencePerParty() {
    SettlementCalculation calc = settle();

    // L1: 600.00 + 79.87 = 679.87 → no difference; L2: 201.64 + 20.13 = 221.77 vs 221.78
    assertThat(calc.party(L1).orElseThrow().roundingDifference()).isEqualTo(Money.ZERO);
    assertThat(calc.party(L2).orElseThrow().roundingDifference()).isEqualTo(m("0.01"));
  }

  @Test
  @DisplayName("F-43, E-02: VZ_IST is credited, VZ_SOLL and the difference are informative")
  void prepaymentsPaidAndDue() {
    PartySettlementResult l1 = settle().party(L1).orElseThrow();

    assertThat(l1.prepayments()).hasSize(2);
    assertThat(l1.prepaymentsPaid()).isEqualTo(m("900.00"));
    assertThat(l1.prepaymentsDue()).isEqualTo(m("960.00"));
    assertThat(l1.prepaymentsDifference()).isEqualTo(m("-60.00"));
  }

  @Test
  @DisplayName("R-11: balance = VZ_IST − cost share; > 0 credit, < 0 amount due")
  void balance() {
    SettlementCalculation calc = settle();
    PartySettlementResult l1 = calc.party(L1).orElseThrow();
    PartySettlementResult l2 = calc.party(L2).orElseThrow();

    assertThat(l1.balance()).isEqualTo(m("220.13"));
    assertThat(l1.isCredit()).isTrue();
    assertThat(l1.isAmountDue()).isFalse();
    assertThat(l2.balance()).isEqualTo(m("-71.78"));
    assertThat(l2.isAmountDue()).isTrue();
    assertThat(l2.isCredit()).isFalse();
  }

  @Test
  @DisplayName("R-11: a balance of exactly 0 is neither credit nor amount due")
  void settledBalance() {
    List<LeasePrepayments> exact =
        List.of(
            new LeasePrepayments(
                L1, List.of(prepayment(ChargeType.PREPAYMENT_OPERATING, "679.87", "679.87"))));

    PartySettlementResult l1 =
        engine.settle(input(items(), null, List.of(), exact)).party(L1).orElseThrow();

    assertThat(l1.balance()).isEqualTo(Money.ZERO);
    assertThat(l1.isCredit()).isFalse();
    assertThat(l1.isAmountDue()).isFalse();
  }

  @Test
  @DisplayName("R-15: effective prepayment per month = cost share / usage days × Tage_P / 12")
  void effectiveMonthlyPrepayment() {
    SettlementCalculation calc = settle();

    // L1: 679.8687… × 365 / (365 × 12) = 56.6557…; L2: 221.7751… × 365 / (184 × 12) = 36.6612…
    assertThat(calc.party(L1).orElseThrow().effectiveMonthlyPrepayment().rounded())
        .isEqualTo(m("56.66"));
    assertThat(calc.party(L2).orElseThrow().effectiveMonthlyPrepayment().rounded())
        .isEqualTo(m("36.66"));
  }

  @Test
  @DisplayName("F-42: usage period and days per party for the result overview and the letter")
  void usagePeriodAndDays() {
    PartySettlementResult l2 = settle().party(L2).orElseThrow();

    assertThat(l2.usagePeriod()).isEqualTo(DateRange.of(d("2025-07-01"), d("2025-12-31")));
    assertThat(l2.usageDays()).isEqualTo(184);
  }

  @Test
  @DisplayName("F-45: the party's lines carry amount, key, total units, units and share")
  void partyLines() {
    PartySettlementResult l2 = settle().party(L2).orElseThrow();

    assertThat(l2.lines()).hasSize(2);
    PartyCostLine grundsteuer = l2.lines().getFirst();
    assertThat(grundsteuer.kind()).isEqualTo(CostShareKind.COST_ITEM);
    assertThat(grundsteuer.costItemId()).isEqualTo(1L);
    assertThat(grundsteuer.name()).isEqualTo("Grundsteuer");
    assertThat(grundsteuer.keyCode()).isEqualTo("NHN");
    assertThat(grundsteuer.amount()).isEqualTo(m("1000.00"));
    assertThat(grundsteuer.totalUnits()).isEqualByComparingTo("36500");
    assertThat(grundsteuer.units()).isEqualByComparingTo("7360");
    assertThat(grundsteuer.share().rounded()).isEqualTo(m("201.64"));
  }

  @Test
  @DisplayName("F-43: a lease with prepayments but no usage is settled: it gets its VZ_IST back")
  void prepaymentsWithoutUsage() {
    List<LeasePrepayments> withL3 = new ArrayList<>(prepayments());
    withL3.add(
        new LeasePrepayments(
            L3, List.of(prepayment(ChargeType.PREPAYMENT_OPERATING, "50.00", "50.00"))));

    PartySettlementResult l3 =
        engine.settle(input(items(), null, List.of(), withL3)).party(L3).orElseThrow();

    assertThat(l3.usagePeriod()).isNull();
    assertThat(l3.usageDays()).isZero();
    assertThat(l3.lines()).isEmpty();
    assertThat(l3.costShare()).isEqualTo(Money.ZERO);
    assertThat(l3.balance()).isEqualTo(m("50.00"));
    assertThat(l3.effectiveMonthlyPrepayment()).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-43: prepayments of a lease given in several entries are added up")
  void prepaymentsInSeveralEntries() {
    List<LeasePrepayments> split =
        List.of(
            new LeasePrepayments(
                L2, List.of(prepayment(ChargeType.PREPAYMENT_OPERATING, "200.00", "100.00"))),
            new LeasePrepayments(
                L2, List.of(prepayment(ChargeType.PREPAYMENT_HEATING, "100.00", "50.00"))));

    PartySettlementResult l2 =
        engine.settle(input(items(), null, List.of(), split)).party(L2).orElseThrow();

    assertThat(l2.prepaymentsPaid()).isEqualTo(m("150.00"));
    assertThat(l2.prepaymentsDue()).isEqualTo(m("300.00"));
  }

  @Test
  @DisplayName(
      "T-09 (synthetic): totals of costs, prepayments and balance with rounding difference")
  void totals() {
    SettlementTotals totals = settle().totals();

    assertThat(totals.allocatedCosts()).isEqualTo(m("1100.00"));
    // 679.8687… + 221.7751… = 901.6438… → 901.64; the parties' rounded shares add up to 901.65
    assertThat(totals.tenantCostShare()).isEqualTo(m("901.64"));
    assertThat(totals.roundingDifference()).isEqualTo(m("0.01"));
    assertThat(totals.vacancyShare().rounded()).isEqualTo(m("198.36"));
    assertThat(totals.prepaymentsPaid()).isEqualTo(m("1050.00"));
    assertThat(totals.prepaymentsDue()).isEqualTo(m("1260.00"));
    assertThat(totals.balance()).isEqualTo(m("148.36"));
    assertThat(totals.co2LandlordShare()).isEqualTo(Money.ZERO);
    // costs borne by tenants and vacancy add up to the allocated costs (R-13)
    assertThat(
            totals
                .tenantCostShare()
                .plus(totals.vacancyShare())
                .minus(totals.allocatedCosts())
                .abs()
                .isGreaterThan(m("0.01")))
        .isFalse();
  }

  @Test
  @DisplayName("R-12: the parties' rounded shares may also add up to less than the total (as T-09)")
  void negativeTotalRoundingDifference() {
    List<EngineUnit> units = new ArrayList<>();
    List<EngineLeaseUnit> leaseUnits = new ArrayList<>();
    List<EngineConditionPeriod> conditions = new ArrayList<>();
    for (long i = 1; i <= 3; i++) {
      units.add(EngineUnit.of(i, UnitType.APARTMENT, BigDecimal.TEN));
      leaseUnits.add(new EngineLeaseUnit(10 + i, i, i, BigDecimal.ONE, YEAR_2025));
      conditions.add(new EngineConditionPeriod(i, YEAR_2025, 1));
    }
    SettlementInput thirds =
        new SettlementInput(
            1,
            YEAR_2025,
            units,
            leaseUnits,
            conditions,
            List.of(item(1, "Grundsteuer", AllocationMethod.NHN, "100.00")),
            null,
            null,
            List.of(),
            List.of(),
            List.of());

    SettlementCalculation calc = engine.settle(thirds);

    // 3 × 33.33 = 99.99, but the rounded sum of the unrounded shares is 100.00
    assertThat(calc.parties())
        .extracting(PartySettlementResult::costShare)
        .containsOnly(m("33.33"));
    assertThat(calc.totals().tenantCostShare()).isEqualTo(m("100.00"));
    assertThat(calc.totals().roundingDifference()).isEqualTo(m("-0.01"));
    assertThat(calc.totals().balance()).isEqualTo(m("-100.00"));
  }

  @Test
  @DisplayName("R-15: vacancy rate = Σ (area × vacancy days) / Σ (area × Tage_P)")
  void vacancyRate() {
    // 40 m² × 181 days / (100 m² × 365 days) = 7,240 / 36,500
    assertThat(settle().totals().vacancyRate()).isEqualByComparingTo("0.1983561644");
  }

  @Test
  @DisplayName("R-15: a half-free unit counts with its free share; no area gives a rate of 0")
  void vacancyRateEdgeCases() {
    SettlementInput halfGarage =
        new SettlementInput(
            1,
            YEAR_2025,
            List.of(
                EngineUnit.of(1, UnitType.APARTMENT, new BigDecimal("50")),
                EngineUnit.of(2, UnitType.GARAGE, BigDecimal.ZERO)),
            List.of(
                new EngineLeaseUnit(
                    11, L1, 1, new BigDecimal("0.5"), DateRange.from(d("2020-01-01")))),
            List.of(new EngineConditionPeriod(L1, DateRange.from(d("2020-01-01")), 1)),
            List.of(),
            null,
            null,
            List.of(),
            List.of(),
            List.of());
    SettlementInput noArea =
        SettlementInput.occupancy(
            1,
            YEAR_2025,
            List.of(EngineUnit.of(2, UnitType.GARAGE, BigDecimal.ZERO)),
            List.of(),
            List.of());

    assertThat(engine.settle(halfGarage).totals().vacancyRate()).isEqualByComparingTo("0.5");
    assertThat(engine.settle(noArea).totals().vacancyRate()).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("F-42: heating parts are part of the party's lines and cost share (R-07)")
  void heatingLinesInPartyResult() {
    HeatingCostSplit heating =
        HeatingCostSplit.of(
            1, 2025, m("1000.00"), Money.ZERO, new BigDecimal("70"), AllocationMethod.NHN);
    List<ConsumptionReadingSummary> readings =
        List.of(
            new ConsumptionReadingSummary(1, 1, 2025, "WVZ", 1, 11L, new BigDecimal("600")),
            new ConsumptionReadingSummary(2, 1, 2025, "WVZ", 2, 12L, new BigDecimal("300")),
            new ConsumptionReadingSummary(3, 1, 2025, "WVZ", 2, null, new BigDecimal("100")));

    SettlementCalculation calc = engine.settle(input(List.of(), heating, readings, prepayments()));
    PartySettlementResult l1 = calc.party(L1).orElseThrow();

    // base 300 × 21,900 / 36,500 = 180.00; consumption 700 × 600 / 1,000 = 420.00
    assertThat(l1.lines())
        .extracting(PartyCostLine::kind)
        .containsExactly(CostShareKind.HEATING_BASE, CostShareKind.HEATING_CONSUMPTION);
    assertThat(l1.costShare()).isEqualTo(m("600.00"));
    assertThat(calc.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName(
      "R-13: allocation problems are kept and block the release, the parties are still settled")
  void problemsBlockRelease() {
    List<CostItemSummary> withFest = new ArrayList<>(items());
    withFest.add(item(3, "Hauswart", AllocationMethod.FEST, "50.00"));

    SettlementCalculation calc = engine.settle(input(withFest, null, List.of(), prepayments()));

    assertThat(calc.releaseAllowed()).isFalse();
    assertThat(calc.allocation().problems()).isNotEmpty();
    assertThat(calc.party(L1).orElseThrow().costShare()).isEqualTo(m("679.87"));
    assertThat(calc.party(99)).isEmpty();
    assertThat(calc.parties()).extracting(PartySettlementResult::leaseId).containsExactly(L1, L2);
  }
}
