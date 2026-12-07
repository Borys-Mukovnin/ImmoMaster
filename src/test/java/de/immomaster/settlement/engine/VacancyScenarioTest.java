package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Acceptance scenario T-16 (synthetic): a unit without a lease from 01.03. to 31.05.2025 (E-10,
 * R-02). The vacancy counts to the total units, its share goes to the landlord, and the tenants pay
 * only for their own usage (R-05, R-06, R-13).
 */
class VacancyScenarioTest {

  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);
  private static final long APARTMENT_1 = 1;
  private static final long APARTMENT_2 = 2;
  private static final long LEASE_UNTIL_FEB = 11;
  private static final long LEASE_FROM_JUNE = 12;
  private static final long LEASE_ALL_YEAR = 13;

  /** Only in the comparison variant: lets apartment 1 during the gap. */
  private static final long LEASE_IN_GAP = 14;

  private static final List<Long> TENANTS =
      List.of(LEASE_UNTIL_FEB, LEASE_FROM_JUNE, LEASE_ALL_YEAR);

  private final SettlementEngine engine = new SettlementEngine();

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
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
        Money.of(amount));
  }

  /**
   * Apartment 1 (60 m²): let until 28.02. (2 persons) and again from 01.06. (1 person). Apartment 2
   * (45 m²): let all year (3 persons). With {@code gapLet}, a fourth lease (1 person) fills
   * 01.03.–31.05.
   */
  private static SettlementInput input(boolean gapLet) {
    List<EngineLeaseUnit> leaseUnits =
        new ArrayList<>(
            List.of(
                new EngineLeaseUnit(
                    111,
                    LEASE_UNTIL_FEB,
                    APARTMENT_1,
                    BigDecimal.ONE,
                    DateRange.of(d("2022-04-01"), d("2025-02-28"))),
                new EngineLeaseUnit(
                    112,
                    LEASE_FROM_JUNE,
                    APARTMENT_1,
                    BigDecimal.ONE,
                    DateRange.from(d("2025-06-01"))),
                new EngineLeaseUnit(
                    113,
                    LEASE_ALL_YEAR,
                    APARTMENT_2,
                    BigDecimal.ONE,
                    DateRange.from(d("2020-01-01")))));
    List<EngineConditionPeriod> conditions =
        new ArrayList<>(
            List.of(
                new EngineConditionPeriod(
                    LEASE_UNTIL_FEB, DateRange.of(d("2022-04-01"), d("2025-02-28")), 2),
                new EngineConditionPeriod(LEASE_FROM_JUNE, DateRange.from(d("2025-06-01")), 1),
                new EngineConditionPeriod(LEASE_ALL_YEAR, DateRange.from(d("2020-01-01")), 3)));
    if (gapLet) {
      DateRange gap = DateRange.of(d("2025-03-01"), d("2025-05-31"));
      leaseUnits.add(new EngineLeaseUnit(114, LEASE_IN_GAP, APARTMENT_1, BigDecimal.ONE, gap));
      conditions.add(new EngineConditionPeriod(LEASE_IN_GAP, gap, 1));
    }
    return new SettlementInput(
        1,
        YEAR_2025,
        List.of(
            EngineUnit.of(APARTMENT_1, UnitType.APARTMENT, bd("60")),
            EngineUnit.of(APARTMENT_2, UnitType.APARTMENT, bd("45"))),
        leaseUnits,
        conditions,
        List.of(
            item(1, "Grundsteuer", AllocationMethod.NHN, "1050.00"),
            item(2, "Treppenhausreinigung", AllocationMethod.MSE, "500.00"),
            item(3, "Wasser", AllocationMethod.PNZ, "300.00")),
        null,
        null,
        List.of(),
        List.of(),
        List.of());
  }

  private static CostShareLine line(CostAllocation allocation, AllocationMethod method) {
    return allocation.lines().stream().filter(l -> l.method() == method).findFirst().orElseThrow();
  }

  @Test
  @DisplayName(
      "T-16/E-10: a unit without a lease 01.03.–31.05. forms one vacancy segment of 92 days")
  void vacancySegment() {
    SettlementResult result = engine.calculate(input(false));

    assertThat(result.vacancySegments())
        .singleElement()
        .satisfies(s -> {
          assertThat(s.rentalUnitId()).isEqualTo(APARTMENT_1);
          assertThat(s.range()).isEqualTo(DateRange.of(d("2025-03-01"), d("2025-05-31")));
          assertThat(s.days()).isEqualTo(92);
          assertThat(s.householdSize()).isZero();
          assertThat(s.share()).isEqualByComparingTo(BigDecimal.ONE);
        });
    assertThat(result.usageDays(LEASE_UNTIL_FEB)).isEqualTo(59);
    assertThat(result.usageDays(LEASE_FROM_JUNE)).isEqualTo(214);
    assertThat(result.usageDays(LEASE_ALL_YEAR)).isEqualTo(365);
  }

  @Test
  @DisplayName(
      "T-16/R-06: the vacancy share goes to the landlord; NHN shares as if the gap were let")
  void vacancyShareToLandlord() {
    SettlementInput input = input(false);
    SettlementResult result = engine.calculate(input);
    CostAllocation allocation = engine.allocateCosts(input, result);
    CostAllocation gapLet = engine.allocateCosts(input(true), engine.calculate(input(true)));

    // NHN: vacancy 60 m² × 92 days of G = 105 m² × 365 days
    CostShareLine nhn = line(allocation, AllocationMethod.NHN);
    assertThat(nhn.vacancyUnits()).isEqualByComparingTo(bd("5520"));
    assertThat(nhn.totalUnits()).isEqualByComparingTo(bd("38325"));
    assertThat(nhn.vacancyShare())
        .isEqualTo(Money.of("1050.00").times(bd("5520")).dividedBy(bd("38325")));
    // the vacancy is not spread over the tenants: each pays what it would pay if the gap were let,
    // and the landlord pays what the lease in the gap would pay
    CostShareLine nhnGapLet = line(gapLet, AllocationMethod.NHN);
    for (long tenant : TENANTS) {
      assertThat(nhn.shareOf(tenant)).isEqualTo(nhnGapLet.shareOf(tenant));
    }
    assertThat(nhn.vacancyShare()).isEqualTo(nhnGapLet.shareOf(LEASE_IN_GAP));

    // MSE and PNZ: the vacancy has 0 persons (R-02), so only the area part of MSE is left
    // (AUFRUNDEN(60 / 15) = 4 per day) and PNZ has no vacancy units; the tenants' own units
    // don't change
    CostShareLine mse = line(allocation, AllocationMethod.MSE);
    assertThat(mse.vacancyUnits()).isEqualByComparingTo(bd("368"));
    CostShareLine pnz = line(allocation, AllocationMethod.PNZ);
    assertThat(pnz.vacancyUnits()).isZero();
    assertThat(pnz.vacancyShare()).isEqualTo(Money.ZERO);
    for (AllocationMethod method : List.of(AllocationMethod.MSE, AllocationMethod.PNZ)) {
      CostShareLine line = line(allocation, method);
      for (long tenant : TENANTS) {
        BigDecimal units = result.unitsOf(tenant, method);
        assertThat(units)
            .isEqualByComparingTo(engine.calculate(input(true)).unitsOf(tenant, method));
        assertThat(line.shareOf(tenant))
            .isEqualTo(line.amount().times(units).dividedBy(line.totalUnits()));
      }
    }

    assertThat(allocation.vacancyShare())
        .isEqualTo(nhn.vacancyShare().plus(mse.vacancyShare()).plus(pnz.vacancyShare()));
    assertThat(allocation.costShareOf(LEASE_IN_GAP)).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("T-16/R-13: with the vacancy every line meets the control totals; release allowed")
  void controlTotals() {
    SettlementInput input = input(false);
    CostAllocation allocation = engine.allocateCosts(input, engine.calculate(input));

    assertThat(allocation.problems()).isEmpty();
    assertThat(allocation.lines()).hasSize(3);
    for (CostShareLine line : allocation.lines()) {
      assertThat(line.unitsTotal()).isEqualByComparingTo(line.totalUnits());
      assertThat(
              line.sharesTotal().minus(line.amount()).abs().isGreaterThan(CostShareLine.TOLERANCE))
          .isFalse();
      assertThat(line.controlTotalsMatch()).isTrue();
    }
    Money tenantsAndLandlord =
        Money.sum(TENANTS.stream().map(allocation::costShareOf).toList())
            .plus(allocation.vacancyShare());
    assertThat(tenantsAndLandlord.minus(Money.of("1850.00")).abs().isGreaterThan(Money.of("0.003")))
        .isFalse();
    assertThat(allocation.releaseAllowed()).isTrue();
  }
}
