package de.immomaster.costs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CostApiTest {

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
  }

  private static CostItemSummary item(
      long id, int year, Integer betrkv, String name, String factor, String amount) {
    return new CostItemSummary(
        id,
        1,
        year,
        10,
        "Kostenart",
        betrkv,
        true,
        false,
        name,
        null,
        null,
        null,
        "NHN",
        AllocationMethod.NHN,
        bd(factor),
        Money.of(amount));
  }

  // Synthetic table: 10 × 80 + 2 × 100 = 1000 (January and February 100).
  private static DegreeDayTable table(int validFrom) {
    List<BigDecimal> values = new ArrayList<>(Collections.nCopies(12, bd("80")));
    values.set(0, bd("100"));
    values.set(1, bd("100"));
    return new DegreeDayTable(validFrom, values);
  }

  @Test
  @DisplayName("R-06: allocation amount = sum of invoices × allocation factor, unrounded")
  void allocationAmount() {
    assertThat(item(1, 2025, 2, "Wasser", "1.0", "1200.00").allocationAmount())
        .isEqualTo(Money.of("1200"));
    assertThat(item(1, 2025, 2, "Wasser", "0.333333", "100.00").allocationAmount())
        .isEqualTo(Money.of("33.3333"));
    assertThatThrownBy(() -> item(1, 2025, 2, "Wasser", "0", "1.00"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("T-08: heating costs 2,689.53 € split 70 % → base (AGT) 806.86 €, WVZ 1,882.67 €")
  void heatingSplitT08() {
    // Fuel costs 2,175.55 € (T-06) + ancillary costs 166.12 € + 347.86 €.
    HeatingCostSplit split =
        HeatingCostSplit.of(
            1,
            2025,
            Money.of("2175.55"),
            Money.of("166.12").plus(Money.of("347.86")),
            bd("70"),
            AllocationMethod.AGT);
    assertThat(split.heatingCosts().rounded()).isEqualTo(Money.of("2689.53"));
    assertThat(split.baseCosts().rounded()).isEqualTo(Money.of("806.86"));
    assertThat(split.consumptionCosts().rounded()).isEqualTo(Money.of("1882.67"));
    assertThat(split.baseCosts().plus(split.consumptionCosts())).isEqualTo(split.heatingCosts());
  }

  @Test
  @DisplayName("BR-07: consumption share outside 50–70 % and keys other than AGT/NHN are rejected")
  void heatingSplitValidation() {
    Money fuel = Money.of("1000");
    assertThatThrownBy(
            () -> HeatingCostSplit.of(1, 2025, fuel, Money.ZERO, bd("75"), AllocationMethod.AGT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> HeatingCostSplit.of(1, 2025, fuel, Money.ZERO, bd("49.99"), AllocationMethod.AGT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> HeatingCostSplit.of(1, 2025, fuel, Money.ZERO, bd("60"), AllocationMethod.WVZ))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(HeatingCostSplit.of(1, 2025, fuel, Money.ZERO, bd("50"), AllocationMethod.NHN))
        .extracting(HeatingCostSplit::baseCosts)
        .isEqualTo(Money.of("500"));
    assertThatThrownBy(() ->
            new HeatingCostSplit(
                1,
                2025,
                fuel,
                Money.ZERO,
                Money.of("999"),
                bd("70"),
                AllocationMethod.AGT,
                Money.of("300"),
                Money.of("699")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new HeatingCostSplit(
                1,
                2025,
                fuel,
                Money.ZERO,
                fuel,
                bd("70"),
                AllocationMethod.AGT,
                Money.of("300"),
                Money.of("699")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("T-23: CO2 costs 1,000 € at 20 % → landlord 200.00 €, tenants 800.00 €")
  void co2SplitT23() {
    Co2CostSplit split =
        Co2CostSplit.of(1, 2025, Money.of("1000"), bd("19000"), bd("19"), bd("20"));
    assertThat(split.landlordShare()).isEqualTo(Money.of("200"));
    assertThat(split.tenantShare()).isEqualTo(Money.of("800"));
    Co2CostSplit pellets = Co2CostSplit.of(1, 2025, Money.ZERO, bd("0"), bd("0"), bd("0"));
    assertThat(pellets.tenantShare()).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("R-09: CO2 split rejects negative values, shares above 100 % and wrong sums")
  void co2SplitValidation() {
    assertThatThrownBy(() -> Co2CostSplit.of(1, 2025, Money.of("-1"), bd("0"), bd("0"), bd("0")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Co2CostSplit.of(1, 2025, Money.of("1"), bd("0"), bd("0"), bd("101")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Co2CostSplit.of(1, 2025, Money.of("1"), bd("0"), bd("0"), bd("-1")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new Co2CostSplit(
                1, 2025, Money.of("10"), bd("1"), bd("1"), bd("10"), Money.of("1"), Money.of("8")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-36: consumption readings are non-negative; no lease unit means vacancy")
  void consumptionReading() {
    assertThat(new ConsumptionReadingSummary(1, 1, 2025, "WVZ", 5, null, bd("12.5")).isVacancy())
        .isTrue();
    assertThat(new ConsumptionReadingSummary(1, 1, 2025, "WVZ", 5, 7L, bd("0")).isVacancy())
        .isFalse();
    assertThatThrownBy(() -> new ConsumptionReadingSummary(1, 1, 2025, "WVZ", 5, 7L, bd("-1")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("BR-07: degree-day table needs 12 values between 0 and 1000 summing to 1000")
  void degreeDayValidation() {
    assertThat(table(2025).forMonth(1)).isEqualByComparingTo("100");
    assertThat(table(2025).forMonth(12)).isEqualByComparingTo("80");
    assertThatThrownBy(() -> new DegreeDayTable(2025, Collections.nCopies(11, bd("80"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DegreeDayTable(2025, Collections.nCopies(12, bd("80"))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("1000");
    List<BigDecimal> negative = new ArrayList<>(Collections.nCopies(12, bd("0")));
    negative.set(0, bd("1001"));
    negative.set(1, bd("-1"));
    assertThatThrownBy(() -> new DegreeDayTable(2025, negative))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("R-04: degree days are prorated by used days per month, also across years")
  void degreeDaysR04() {
    DegreeDayTable table = table(2025);
    assertThat(table.degreeDays(DateRange.ofYear(2025))).isEqualByComparingTo("1000");
    // 1–14 February 2024 (leap year): 100 × 14 / 29
    assertThat(table.degreeDays(DateRange.of(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 14))))
        .isEqualByComparingTo("48.2758620690");
    // 17 Dec 2024 – 15 Jan 2025: 80 × 15/31 + 100 × 15/31
    assertThat(
            table.degreeDays(DateRange.of(LocalDate.of(2024, 12, 17), LocalDate.of(2025, 1, 15))))
        .isEqualByComparingTo("87.0967741936");
  }

  @Test
  @DisplayName("F-42 fixture: filters by property and year, sorts by BetrKV number then name")
  void fixture() {
    CostItemSummary custom = item(3, 2025, null, "Eigene Kostenart", "1", "5");
    CostItemSummary water = item(2, 2025, 2, "Wasser", "1", "10");
    CostItemSummary tax = item(1, 2025, 1, "Grundsteuer", "1", "20");
    CostItemSummary otherYear = item(4, 2024, 1, "Grundsteuer", "1", "20");
    HeatingCostSplit heating =
        HeatingCostSplit.of(1, 2025, Money.of("100"), Money.ZERO, bd("70"), AllocationMethod.AGT);
    Co2CostSplit co2 = Co2CostSplit.of(1, 2025, Money.of("10"), bd("1"), bd("1"), bd("0"));
    ConsumptionReadingSummary reading =
        new ConsumptionReadingSummary(1, 1, 2025, "WVZ", 5, 7L, bd("3"));
    CostService costs =
        new InMemoryCostService()
            .withCostItems(custom, water, tax, otherYear)
            .withHeatingCostSplit(heating)
            .withCo2CostSplit(co2)
            .withConsumptionReadings(reading)
            .withDegreeDayTable(table(2020))
            .withDegreeDayTable(table(2025));

    assertThat(costs.costItems(1, 2025)).containsExactly(tax, water, custom);
    assertThat(costs.costItems(2, 2025)).isEmpty();
    assertThat(costs.heatingCostSplit(1, 2025)).contains(heating);
    assertThat(costs.heatingCostSplit(1, 2024)).isEmpty();
    assertThat(costs.co2CostSplit(1, 2025)).contains(co2);
    assertThat(costs.consumptionReadings(1, 2025)).containsExactly(reading);
    assertThat(costs.consumptionReadings(1, 2024)).isEmpty();
    assertThat(costs.degreeDayTable(2024))
        .get()
        .extracting(DegreeDayTable::validFromYear)
        .isEqualTo(2020);
    assertThat(costs.degreeDayTable(2026))
        .get()
        .extracting(DegreeDayTable::validFromYear)
        .isEqualTo(2025);
    assertThat(costs.degreeDayTable(2019)).isEmpty();
  }

  @Test
  @DisplayName("F-62: monthly expense entries require month and amount")
  void monthlyExpense() {
    assertThat(new CashflowQuery.MonthlyExpense(YearMonth.of(2025, 1), Money.ZERO).amount())
        .isEqualTo(Money.ZERO);
    assertThatThrownBy(() -> new CashflowQuery.MonthlyExpense(null, Money.ZERO))
        .isInstanceOf(NullPointerException.class);
    assertThat(new CostDataChangedEvent(1, 2025).year()).isEqualTo(2025);
  }
}
