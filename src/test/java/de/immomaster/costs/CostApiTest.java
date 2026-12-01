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
        "Wohnfläche",
        AllocationMethod.NHN,
        bd(factor),
        1,
        Money.of(amount));
  }

  // Months needed for T-05: January 170, February 150, March 130; the rest adds up to 1000.
  private static DegreeDayTable t05Table(int validFrom) {
    return new DegreeDayTable(
        validFrom,
        List.of("170", "150", "130", "70", "70", "70", "60", "60", "60", "60", "50", "50").stream()
            .map(BigDecimal::new)
            .toList());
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
    assertThatThrownBy(() ->
            new CostItemSummary(
                1,
                1,
                2025,
                10,
                "Kostenart",
                2,
                true,
                false,
                "Wasser",
                null,
                null,
                null,
                "NHN",
                "Wohnfläche",
                AllocationMethod.NHN,
                BigDecimal.ONE,
                -1,
                Money.ZERO))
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
    // parts add up, but do not match v = 70 %
    assertThatThrownBy(() ->
            new HeatingCostSplit(
                1,
                2025,
                fuel,
                Money.ZERO,
                fuel,
                bd("70"),
                AllocationMethod.AGT,
                Money.of("400"),
                Money.of("600")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName(
      "T-23 (split part): 1,000 € at 20 % → landlord 200.00 €, tenants 800.00 €; tier lookup in #67")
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
    // shares add up, but the landlord share does not match 10 %
    assertThatThrownBy(() ->
            new Co2CostSplit(
                1, 2025, Money.of("10"), bd("1"), bd("1"), bd("10"), Money.of("2"), Money.of("8")))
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
    assertThatThrownBy(() -> table(2025).forMonth(0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> table(2025).forMonth(13)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("T-05: degree days of month parts, a single day and a leap-year February")
  void degreeDaysT05() {
    DegreeDayTable table = t05Table(2025);
    assertThat(table.degreeDays(DateRange.ofMonth(YearMonth.of(2025, 1))))
        .isEqualByComparingTo("170");
    assertThat(
            table
                .degreeDays(DateRange.of(LocalDate.of(2025, 3, 10), LocalDate.of(2025, 3, 20)))
                .setScale(2, java.math.RoundingMode.HALF_UP))
        .isEqualByComparingTo("46.13");
    LocalDate day = LocalDate.of(2025, 2, 15);
    assertThat(table.degreeDays(DateRange.of(day, day)).setScale(2, java.math.RoundingMode.HALF_UP))
        .isEqualByComparingTo("5.36");
    assertThat(table.degreeDays(DateRange.ofMonth(YearMonth.of(2028, 2))))
        .isEqualByComparingTo("150");
    assertThatThrownBy(() -> table.degreeDays(DateRange.from(day)))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("R-04/R-01: CostService.degreeDays uses the table valid in each year of the period")
  void degreeDaysAcrossTables() {
    CostService costs =
        new InMemoryCostService()
            .withDegreeDayTable(table(2024))
            .withDegreeDayTable(t05Table(2025));
    // 1–31 Dec 2024 with the 2024 table (80) + 1–31 Jan 2025 with the 2025 table (170)
    assertThat(costs.degreeDays(DateRange.of(LocalDate.of(2024, 12, 1), LocalDate.of(2025, 1, 31))))
        .isEqualByComparingTo("250");
    assertThatThrownBy(() ->
            costs.degreeDays(DateRange.of(LocalDate.of(2023, 12, 1), LocalDate.of(2024, 1, 31))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("2023");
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
