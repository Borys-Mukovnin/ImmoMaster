package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read access to the cost data for the settlement (F-42): cost items with their amounts, the
 * heating cost split (F-34, R-07), consumption readings and degree days. All amounts unrounded
 * (R-12).
 */
@Service
// The settlement catches the BusinessExceptions of these reads to show them in the pre-check
// (F-41),
// so they must not mark its surrounding transaction rollback-only.
@Transactional(readOnly = true, noRollbackFor = BusinessException.class)
class CostServiceImpl implements CostService {

  /** Default consumption share v when the property has no heating settings (E-06). */
  static final BigDecimal DEFAULT_CONSUMPTION_SHARE = BigDecimal.valueOf(70);

  /** Decimal places of s, kg CO2 per m² and year (R-09); far finer than the tier bounds. */
  private static final int SPECIFIC_EMISSIONS_SCALE = 10;

  private static final Comparator<CostItemSummary> ITEM_ORDER =
      Comparator.comparing(
              CostItemSummary::betrkvNumber, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(CostItemSummary::name)
          .thenComparing(CostItemSummary::id);

  private final CostItemRepository items;
  private final InvoiceRepository invoices;
  private final ConsumptionReadingRepository readings;
  private final Co2CostRepository co2Costs;
  private final FuelService fuel;
  private final DegreeDayService degreeDays;
  private final PropertyService properties;
  private final SystemParameters parameters;

  CostServiceImpl(
      CostItemRepository items,
      InvoiceRepository invoices,
      ConsumptionReadingRepository readings,
      Co2CostRepository co2Costs,
      FuelService fuel,
      DegreeDayService degreeDays,
      PropertyService properties,
      SystemParameters parameters) {
    this.items = items;
    this.invoices = invoices;
    this.readings = readings;
    this.co2Costs = co2Costs;
    this.fuel = fuel;
    this.degreeDays = degreeDays;
    this.properties = properties;
    this.parameters = parameters;
  }

  @Override
  public List<CostItemSummary> costItems(long propertyId, int year) {
    Map<Long, InvoiceRepository.InvoiceTotal> totals =
        invoices.totalsPerCostItem(propertyId, year).stream()
            .collect(
                Collectors.toMap(
                    InvoiceRepository.InvoiceTotal::getCostItemId, Function.identity()));
    return items.findByPropertyIdAndYearOrderByNameAsc(propertyId, year).stream()
        .map(item -> toSummary(item, totals.get(item.getId())))
        .sorted(ITEM_ORDER)
        .toList();
  }

  /**
   * {@inheritDoc}
   *
   * <p>H = fuel costs (R-08) + Σ allocation amounts of all items whose cost type is flagged
   * "Heizkosten" and that may be passed on to tenants; non-allocatable ones are borne by the
   * landlord like any other non-allocatable item. v and the base-cost key come from the property;
   * without settings the defaults 70 % and AGT apply (E-06).
   *
   * @throws BusinessException if the fuel costs cannot be calculated (e.g. a missing stock reading)
   */
  @Override
  public Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year) {
    Optional<FuelCosts> fuelCosts = fuel.fuelCosts(propertyId, year);
    List<CostItemSummary> heatingItems =
        costItems(propertyId, year).stream()
            .filter(item -> item.heating() && item.allocatable())
            .toList();
    if (fuelCosts.isEmpty() && heatingItems.isEmpty()) {
      return Optional.empty();
    }
    Money ancillary =
        Money.sum(heatingItems.stream().map(CostItemSummary::allocationAmount).toList());
    Optional<HeatingSettings> settings = properties.heatingSettings(propertyId);
    BigDecimal share =
        settings.map(HeatingSettings::heatingConsumptionShare).orElse(DEFAULT_CONSUMPTION_SHARE);
    AllocationMethod baseKey =
        settings
            .map(HeatingSettings::baseCostAllocationKey)
            .map(CostServiceImpl::toAllocationMethod)
            .orElse(AllocationMethod.AGT);
    if (share.compareTo(HeatingCostSplit.MIN_CONSUMPTION_SHARE) < 0
        || share.compareTo(HeatingCostSplit.MAX_CONSUMPTION_SHARE) > 0) {
      throw new BusinessException(
          "Der Verbrauchsanteil der Heizkosten muss zwischen 50 und 70 % liegen.");
    }
    return Optional.of(
        HeatingCostSplit.of(
            propertyId,
            year,
            fuelCosts.map(FuelCosts::fuelCosts).orElse(Money.ZERO),
            ancillary,
            share,
            baseKey));
  }

  /**
   * {@inheritDoc}
   *
   * <p>s = emissions / total living area of the property (R-09); the landlord percentage comes from
   * the tier table in the system parameter {@code costs.co2-tiers}. For wood fuels such as wood
   * pellets the CO2 costs are 0 € (E-07), even without a record, so the letter can show them; a
   * recorded amount above 0 € is refused instead of being dropped. s is cut off (not rounded up) at
   * 10 decimal places, so a value never moves into a higher tier.
   *
   * @throws BusinessException if the tier table is invalid, emissions are recorded for a property
   *     without living area, or an amount above 0 € is recorded for a wood fuel
   */
  @Override
  public Optional<Co2CostSplit> co2CostSplit(long propertyId, int year) {
    Optional<Co2Cost> recorded = co2Costs.findByPropertyIdAndYear(propertyId, year);
    boolean woodFuel =
        properties
            .heatingSettings(propertyId)
            .map(HeatingSettings::fuelType)
            .map(CostServiceImpl::isWoodFuel)
            .orElse(false);
    if (recorded.isEmpty() && !woodFuel) {
      return Optional.empty();
    }
    BigDecimal emissions = recorded.map(Co2Cost::getEmissionsKg).orElse(BigDecimal.ZERO);
    BigDecimal area =
        emissions.signum() > 0 ? properties.totalLivingArea(propertyId) : BigDecimal.ZERO;
    BigDecimal specificEmissions =
        area.signum() > 0
            ? emissions.divide(area, SPECIFIC_EMISSIONS_SCALE, RoundingMode.DOWN)
            : BigDecimal.ZERO;
    if (woodFuel) {
      if (recorded.isPresent() && recorded.get().getAmount().isPositive()) {
        // e.g. "Erdgas + Holz": never drop recorded money silently, let the pre-check show it
        throw new BusinessException(
            "Für Holzbrennstoffe fallen keine CO2-Kosten an. Bitte den erfassten CO2-Betrag oder"
                + " die Brennstoffart der Liegenschaft prüfen.");
      }
      return Optional.of(
          Co2CostSplit.of(
              propertyId, year, Money.ZERO, emissions, specificEmissions, BigDecimal.ZERO));
    }
    if (emissions.signum() > 0 && area.signum() <= 0) {
      throw new BusinessException(
          "Die Liegenschaft hat keine Wohnfläche; der CO2-Ausstoß je m² kann nicht berechnet"
              + " werden.");
    }
    BigDecimal landlordPercent = Co2Tiers.from(parameters).landlordSharePercent(specificEmissions);
    return Optional.of(
        Co2CostSplit.of(
            propertyId,
            year,
            recorded.get().getAmount(),
            emissions,
            specificEmissions,
            landlordPercent));
  }

  /**
   * Whether the fuel is wood (e.g. "Holzpellets", "Pellets", "Hackschnitzel"): no CO2 price under
   * the BEHG (E-07). The fuel type is free text in masterdata, so it is matched by keyword.
   */
  static boolean isWoodFuel(String fuelType) {
    String fuel = fuelType.toLowerCase(Locale.ROOT);
    return fuel.contains("holz") || fuel.contains("pellet") || fuel.contains("hackschnitzel");
  }

  @Override
  public List<ConsumptionReadingSummary> consumptionReadings(long propertyId, int year) {
    return readings.findByPropertyIdAndYearOrderByRentalUnitIdAsc(propertyId, year).stream()
        .map(r ->
            new ConsumptionReadingSummary(
                r.getId(),
                r.getPropertyId(),
                r.getYear(),
                r.getAllocationKey().getCode(),
                r.getRentalUnitId(),
                r.getLeaseUnitId(),
                r.getReadingValue()))
        .toList();
  }

  @Override
  public Optional<DegreeDayTable> degreeDayTable(int year) {
    return degreeDays.tableFor(year);
  }

  private static AllocationMethod toAllocationMethod(BaseCostAllocationKey key) {
    return switch (key) {
      case AGT -> AllocationMethod.AGT;
      case NHN -> AllocationMethod.NHN;
    };
  }

  private static CostItemSummary toSummary(
      CostItem item, InvoiceRepository.InvoiceTotal invoiceTotal) {
    CostType type = item.getCostType();
    AllocationKey key = item.getAllocationKey();
    int count = invoiceTotal == null ? 0 : Math.toIntExact(invoiceTotal.getInvoiceCount());
    Money amount = invoiceTotal == null ? Money.ZERO : Money.of(invoiceTotal.getTotal());
    return new CostItemSummary(
        item.getId(),
        item.getPropertyId(),
        item.getYear(),
        type.getId(),
        type.getName(),
        type.getBetrkvNumber(),
        type.isAllocatable(),
        type.isHeating(),
        item.getName(),
        item.getCostGroup(),
        item.getContractor(),
        item.getReference(),
        key.getCode(),
        key.getName(),
        key.getAllocationMethod(),
        item.getAllocationFactor(),
        count,
        amount);
  }
}
