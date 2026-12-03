package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Heating cost split rules of {@link CostServiceImpl} with stubbed data (F-34, E-06, BR-07). */
class CostServiceUnitTest {

  private static final long PROPERTY = 7;

  private final FuelService fuel = mock(FuelService.class);
  private final PropertyService properties = mock(PropertyService.class);
  private final CostItemRepository items = mock(CostItemRepository.class);
  private final InvoiceRepository invoices = mock(InvoiceRepository.class);
  private CostServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new CostServiceImpl(
            items,
            invoices,
            mock(ConsumptionReadingRepository.class),
            mock(Co2CostRepository.class),
            fuel,
            mock(DegreeDayService.class),
            properties,
            SystemParameters.of(Map.of()));
    when(items.findByPropertyIdAndYearOrderByNameAsc(PROPERTY, 2025)).thenReturn(List.of());
    when(invoices.totalsPerCostItem(PROPERTY, 2025)).thenReturn(List.of());
    when(fuel.fuelCosts(PROPERTY, 2025)).thenReturn(Optional.of(fuelCosts("1000.00")));
  }

  private static FuelCosts fuelCosts(String amount) {
    return new FuelCosts(
        PROPERTY,
        2025,
        BigDecimal.ZERO,
        Money.ZERO,
        BigDecimal.TEN,
        Money.of(amount),
        BigDecimal.ZERO,
        Money.ZERO,
        BigDecimal.TEN,
        Money.of(amount));
  }

  private void settings(String share) {
    when(properties.heatingSettings(PROPERTY))
        .thenReturn(
            Optional.of(
                new HeatingSettings(
                    PROPERTY, new BigDecimal(share), BaseCostAllocationKey.AGT, null, null)));
  }

  @Test
  @DisplayName("T-08/BR-07: a consumption share of 75 % is rejected")
  void shareAboveLimit() {
    settings("75");

    assertThatThrownBy(() -> service.heatingCostSplit(PROPERTY, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der Verbrauchsanteil der Heizkosten muss zwischen 50 und 70 % liegen.");
  }

  @Test
  @DisplayName("BR-07: a consumption share below 50 % is rejected, 50 % and 70 % are allowed")
  void shareLimits() {
    settings("49.99");
    assertThatThrownBy(() -> service.heatingCostSplit(PROPERTY, 2025))
        .isInstanceOf(BusinessException.class);

    settings("50");
    assertThat(service.heatingCostSplit(PROPERTY, 2025).orElseThrow().consumptionCosts())
        .isEqualTo(Money.of("500.00"));
    settings("70");
    assertThat(service.heatingCostSplit(PROPERTY, 2025).orElseThrow().consumptionCosts())
        .isEqualTo(Money.of("700.00"));
  }

  @Test
  @DisplayName("E-06: without heating settings the defaults 70 % and AGT apply")
  void defaults() {
    when(properties.heatingSettings(PROPERTY)).thenReturn(Optional.empty());

    HeatingCostSplit split = service.heatingCostSplit(PROPERTY, 2025).orElseThrow();

    assertThat(split.heatingConsumptionShare()).isEqualByComparingTo("70");
    assertThat(split.baseCostAllocationKey()).isEqualTo(AllocationMethod.AGT);
    assertThat(split.baseCosts()).isEqualTo(Money.of("300.00"));
  }
}
