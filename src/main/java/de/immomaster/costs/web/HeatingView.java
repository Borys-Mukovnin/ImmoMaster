package de.immomaster.costs.web;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionSlot;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelStockReadingDetails;
import de.immomaster.costs.HeatingCostSplit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** What the heating page shows, formatted in German (F-33 to F-36). */
final class HeatingView {

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private HeatingView() {}

  /** A fuel delivery in the table. */
  record DeliveryRow(
      long id, String date, String supplier, String quantity, String amount, long version) {

    static DeliveryRow of(FuelDeliveryDetails delivery) {
      return new DeliveryRow(
          delivery.id(),
          formatDate(delivery.deliveryDate()),
          delivery.supplier(),
          formatQuantity(delivery.quantity(), delivery.unit()),
          delivery.amount().format(),
          delivery.version());
    }
  }

  /** A stock reading in the table; {@code value} is only set for the first opening stock. */
  record ReadingRow(
      long id,
      String date,
      String quantity,
      String capacity,
      String method,
      String value,
      long version) {

    static ReadingRow of(FuelStockReadingDetails reading, String unit) {
      return new ReadingRow(
          reading.id(),
          formatDate(reading.readingDate()),
          formatQuantity(reading.quantity(), unit),
          reading.capacity() == null ? null : formatQuantity(reading.capacity(), unit),
          reading.determinationMethod(),
          reading.firstOpeningStock() && reading.value() != null ? reading.value().format() : null,
          reading.version());
    }
  }

  /** One line of a calculation, e.g. "Verbrauch", "7.176 kg", "2.175,55 €". */
  record Line(String label, String quantity, String amount, boolean result) {}

  /** The FIFO valuation of the year (R-08). */
  static List<Line> lines(FuelCosts costs, String unit) {
    return List.of(
        line("Anfangsbestand 01.01.", costs.openingQuantity(), unit, costs.openingValue()),
        line("+ Lieferungen", costs.deliveredQuantity(), unit, costs.deliveredAmount()),
        line("− Endbestand 31.12. (FIFO)", costs.closingQuantity(), unit, costs.closingValue()),
        new Line(
            "= Verbrauch und Brennstoffkosten",
            formatQuantity(costs.consumption(), unit),
            costs.fuelCosts().format(),
            true));
  }

  private static Line line(String label, BigDecimal quantity, String unit, Money amount) {
    return new Line(label, formatQuantity(quantity, unit), amount.format(), false);
  }

  /** The heating costs of the year and their split (R-07). */
  static List<Line> lines(HeatingCostSplit split) {
    BigDecimal consumptionShare = split.heatingConsumptionShare();
    return List.of(
        new Line("Brennstoffkosten", null, split.fuelCosts().format(), false),
        new Line(
            "+ Heiznebenkosten (Kostenarten „Heizkosten“)",
            null,
            split.heatingAncillaryCosts().format(),
            false),
        new Line("= Heizkosten H", null, split.heatingCosts().format(), true),
        new Line(
            "davon Grundkosten, verteilt nach " + baseKey(split.baseCostAllocationKey()),
            percent(BigDecimal.valueOf(100).subtract(consumptionShare)),
            split.baseCosts().format(),
            false),
        new Line(
            "davon Verbrauchskosten, verteilt nach Verbrauchswerten (WVZ)",
            percent(consumptionShare),
            split.consumptionCosts().format(),
            false));
  }

  private static String baseKey(AllocationMethod key) {
    return key == AllocationMethod.NHN ? "Wohnfläche (NHN)" : "Wohnfläche und Gradtagen (AGT)";
  }

  /** The CO2 split of the year (R-09); {@code tier} is null for wood fuels (E-07). */
  record Co2View(
      String specificEmissions,
      Integer tier,
      String amount,
      String landlordPercent,
      String landlordShare,
      String tenantPercent,
      String tenantShare) {

    /** Rounded down, so the value never reaches the limit of the next tier. */
    static Co2View of(Co2CostSplit split, Integer tier) {
      return new Co2View(
          GermanNumbers.quantity(split.specificEmissions().setScale(2, RoundingMode.DOWN))
              + " kg CO2 je m² und Jahr",
          tier,
          split.amount().format(),
          percent(split.landlordSharePercent()),
          split.landlordShare().format(),
          percent(BigDecimal.valueOf(100).subtract(split.landlordSharePercent())),
          split.tenantShare().format());
    }
  }

  /** A user that needs a consumption value; same order as the rows of the form. */
  record UserRow(String unit, String user, String period, boolean outdated) {

    /** A user that is gone since the page was loaded; saving reports it. */
    static final UserRow UNKNOWN = new UserRow("–", "Nutzer nicht mehr vorhanden", "", true);

    static UserRow of(ConsumptionSlot slot) {
      return new UserRow(
          slot.rentalUnitCode(),
          slot.isVacancy() ? "Leerstand" : "Vertrag " + slot.leaseNumber(),
          formatPeriod(slot.period()),
          slot.outdated());
    }
  }

  private static String formatPeriod(DateRange period) {
    return formatDate(period.start()) + " – " + formatDate(period.end());
  }

  private static String formatDate(LocalDate date) {
    return date.format(GERMAN_DATE);
  }

  private static String formatQuantity(BigDecimal quantity, String unit) {
    return GermanNumbers.quantity(quantity) + (unit == null ? "" : " " + unit);
  }

  private static String percent(BigDecimal percent) {
    return GermanNumbers.quantity(percent) + " %";
  }
}
