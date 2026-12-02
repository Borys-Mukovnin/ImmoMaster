package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.Money;
import de.immomaster.costs.FuelCosts;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FifoValuationTest {

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
  }

  private static FifoValuation.Delivery delivery(String quantity, String amount) {
    return new FifoValuation.Delivery(bd(quantity), Money.of(amount));
  }

  @Test
  @DisplayName("T-06: 9,441 kg / 2,862.23 € + 8,800 kg / 2,587.20 €, end 11,065 kg → 2,175.55 €")
  void referenceYear2025() {
    FuelCosts costs =
        FifoValuation.value(
            1,
            2025,
            bd("9441"),
            Money.of("2862.23"),
            List.of(delivery("8800", "2587.20")),
            bd("11065"));
    assertThat(costs.consumption()).isEqualByComparingTo("7176");
    assertThat(costs.closingValue().rounded()).isEqualTo(Money.of("3273.88"));
    assertThat(costs.fuelCosts().rounded()).isEqualTo(Money.of("2175.55"));
    assertThat(costs.deliveredQuantity()).isEqualByComparingTo("8800");
    assertThat(costs.deliveredAmount()).isEqualTo(Money.of("2587.20"));
  }

  @Test
  @DisplayName("T-07/E-08: FIFO with 2 deliveries: closing 1,500 kg = 1,000 × 0.40 + 500 × 0.35")
  void twoDeliveries() {
    FuelCosts costs =
        FifoValuation.value(
            1,
            2025,
            bd("1000"),
            Money.of("300"),
            List.of(delivery("2000", "700"), delivery("1000", "400")),
            bd("1500"));
    assertThat(costs.consumption()).isEqualByComparingTo("2500");
    assertThat(costs.closingValue()).isEqualTo(Money.of("575"));
    assertThat(costs.fuelCosts()).isEqualTo(Money.of("825"));
  }

  @Test
  @DisplayName("R-08: closing stock within the latest delivery; empty tank; no deliveries")
  void edgeCases() {
    // only part of the last delivery left
    assertThat(
            FifoValuation.value(
                    1, 2025, bd("0"), Money.ZERO, List.of(delivery("1000", "400")), bd("250"))
                .closingValue())
        .isEqualTo(Money.of("100"));
    // everything burnt: closing value 0, costs = everything
    FuelCosts empty =
        FifoValuation.value(
            1, 2025, bd("100"), Money.of("30"), List.of(delivery("200", "70")), bd("0"));
    assertThat(empty.closingValue()).isEqualTo(Money.ZERO);
    assertThat(empty.fuelCosts()).isEqualTo(Money.of("100"));
    // no delivery: consumption from the opening stock at its average price
    FuelCosts noDelivery =
        FifoValuation.value(1, 2025, bd("300"), Money.of("90"), List.of(), bd("100"));
    assertThat(noDelivery.closingValue()).isEqualTo(Money.of("30"));
    assertThat(noDelivery.fuelCosts()).isEqualTo(Money.of("60"));
  }

  @Test
  @DisplayName("R-08: closing stock above opening stock plus deliveries is rejected")
  void negativeConsumption() {
    assertThatThrownBy(() ->
            FifoValuation.value(
                1, 2025, bd("100"), Money.of("30"), List.of(delivery("50", "20")), bd("151")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> delivery("0", "10")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("R-08: FuelCosts only accepts values that add up")
  void fuelCostsInvariants() {
    Money ten = Money.of("10");
    assertThatThrownBy(
            () -> new FuelCosts(1, 2025, bd("10"), ten, bd("5"), ten, bd("3"), ten, bd("11"), ten))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("consumption");
    assertThatThrownBy(() ->
            new FuelCosts(
                1, 2025, bd("10"), ten, bd("5"), ten, bd("3"), ten, bd("12"), Money.of("11")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("fuel costs");
  }
}
