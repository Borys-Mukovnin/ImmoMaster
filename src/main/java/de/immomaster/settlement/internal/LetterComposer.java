package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.Iban;
import de.immomaster.common.text.TextBlocks;
import de.immomaster.costs.AllocationKeyService;
import de.immomaster.costs.AllocationKeySummary;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.PartyRole;
import de.immomaster.masterdata.LetterRecipient;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.settlement.engine.CostShareKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Collects the content of a settlement letter (F-45, E-19) from the stored results of a party and
 * the master, lease and cost data: page 1 cover letter, page 2 allocation table by cost group, key
 * explanations and the heating and CO2 statement. The model is rendered by {@code
 * templates/settlement/pdf/letter.html}.
 */
@Component
class LetterComposer {

  static final Locale GERMAN = Locale.GERMANY;
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd.MM.");
  private static final String OTHER_GROUP = "Weitere Betriebskosten";
  private static final String HEATING_GROUP = "Heizkosten";
  private static final String CO2_GROUP = "CO2-Kosten (Mieteranteil)";

  /**
   * How the key units of each allocation method are calculated. Fallback for the key explanations
   * when a key has no maintained description (E-19).
   */
  private static final Map<AllocationMethod, String> KEY_EXPLANATIONS =
      new EnumMap<>(
          Map.of(
              AllocationMethod.NHN, "Wohn- bzw. Nutzfläche × Anteil × Tage der Nutzung",
              AllocationMethod.MSE, "(Fläche ÷ 15, aufgerundet, + Personen) × Tage",
              AllocationMethod.PNZ, "Personen im Haushalt × Tage der Nutzung",
              AllocationMethod.AWE, "Wohneinheiten (nur Wohnungen) × Anteil × Tage der Nutzung",
              AllocationMethod.AGT, "Wohnfläche × Anteil × Gradtage des Nutzungszeitraums",
              AllocationMethod.WVZ, "gemessener Verbrauch laut Wärmeverbrauchszähler",
              AllocationMethod.FEST, "fest vereinbarter Anteil"));

  private final PropertyService properties;
  private final PersonService persons;
  private final RentalUnitService rentalUnits;
  private final LeaseService leases;
  private final CostService costs;
  private final AllocationKeyService allocationKeys;
  private final TextBlocks texts;

  LetterComposer(
      PropertyService properties,
      PersonService persons,
      RentalUnitService rentalUnits,
      LeaseService leases,
      CostService costs,
      AllocationKeyService allocationKeys,
      TextBlocks texts) {
    this.properties = properties;
    this.persons = persons;
    this.rentalUnits = rentalUnits;
    this.leases = leases;
    this.costs = costs;
    this.allocationKeys = allocationKeys;
    this.texts = texts;
  }

  /** The data of a period that all its letters share. */
  record PeriodData(
      SettlementPeriod period,
      PropertyData property,
      Map<Long, CostItemSummary> costItems,
      HeatingCostSplit heating,
      Co2CostSplit co2,
      Map<Long, LeaseDetails> leases,
      Map<Long, RentalUnitSummary> units,
      Map<String, AllocationKeySummary> allocationKeys) {}

  /**
   * Loads the data shared by all letters of a period.
   *
   * @throws BusinessException if the property does not exist
   */
  PeriodData periodData(SettlementPeriod period) {
    long propertyId = period.getPropertyId();
    PropertyData property =
        properties
            .findDetails(propertyId)
            .orElseThrow(() -> new BusinessException("Die Liegenschaft gibt es nicht mehr."))
            .data();
    Map<Long, CostItemSummary> items =
        costs.costItems(propertyId, period.getYear()).stream()
            .collect(Collectors.toMap(CostItemSummary::id, Function.identity()));
    Map<Long, LeaseDetails> details =
        leases.leaseDetailsOfProperty(propertyId, period.getPeriod()).stream()
            .collect(Collectors.toMap(d -> d.lease().id(), Function.identity(), (a, b) -> a));
    Map<Long, RentalUnitSummary> units =
        rentalUnits
            .findByIds(
                details.values().stream()
                    .flatMap(d -> d.leaseUnits().stream())
                    .map(LeaseUnitSummary::rentalUnitId)
                    .distinct()
                    .toList())
            .stream()
            .collect(Collectors.toMap(RentalUnitSummary::id, Function.identity()));
    return new PeriodData(
        period,
        property,
        items,
        costs.heatingCostSplit(propertyId, period.getYear()).orElse(null),
        co2Split(period),
        details,
        units,
        // read when the letters are created: a letter keeps the texts of its creation (F-46)
        allocationKeys.findAll().stream()
            .collect(
                Collectors.toMap(AllocationKeySummary::code, Function.identity(), (a, b) -> a)));
  }

  /** The split the results were calculated with; live only for periods that did not store it. */
  private Co2CostSplit co2Split(SettlementPeriod period) {
    return (period.isCo2SplitRecorded()
            ? period.getCo2Split()
            : costs.co2CostSplit(period.getPropertyId(), period.getYear()))
        .orElse(null);
  }

  /** Recipient names and the units of a party, for the overview of step 6. */
  record PartyHeader(String leaseNumber, String recipient, String units) {}

  PartyHeader header(PeriodData data, PartySettlement party) {
    LeaseDetails lease = lease(data, party);
    // the first line of the address block names all recipients (E-18)
    return new PartyHeader(
        lease.lease().leaseNumber(),
        recipient(party).addressBlock().getFirst(),
        unitCodes(data, lease, party.getUsagePeriod()));
  }

  /** The lease number, or the lease ID if the lease is gone. */
  String leaseNumber(long leaseId) {
    return leases
        .findById(leaseId)
        .map(de.immomaster.lease.LeaseSummary::leaseNumber)
        .orElse("Vertrag " + leaseId);
  }

  /**
   * Builds the template model of one letter.
   *
   * @param data the period's shared data
   * @param party the party's stored result
   * @param lines the party's stored lines
   * @param letterDate the date printed on the letter
   * @return the model for {@code settlement/pdf/letter}
   * @throws BusinessException if the letter cannot be written, e.g. no bank account for an amount
   *     due
   */
  Map<String, Object> model(
      PeriodData data, PartySettlement party, List<SettlementLine> lines, LocalDate letterDate) {
    SettlementPeriod period = data.period();
    PropertyData property = data.property();
    LeaseDetails lease = lease(data, party);
    String leaseNumber = lease.lease().leaseNumber();
    LetterRecipient recipient = recipient(party);
    String units = unitCodes(data, lease, party.getUsagePeriod());
    String propertyAddress = property.street() + " " + property.houseNumber();
    long periodDays = period.getPeriod().days();

    Map<String, String> placeholders = new LinkedHashMap<>();
    placeholders.put("Jahr", Integer.toString(period.getYear()));
    placeholders.put("Objektanschrift", propertyAddress);
    placeholders.put("Einheit", units);
    placeholders.put("Zeitraum", range(period.getPeriod()));
    placeholders.put("Vertragsnummer", leaseNumber);
    placeholders.put("Betrag", party.getBalance().abs().format());

    Map<String, Object> model = new LinkedHashMap<>();
    model.put("subject", fill(texts.get("settlement.letter.subject"), placeholders));
    model.put("sender", sender(property));
    model.put("recipient", recipient.addressBlock());
    model.put("salutation", recipient.letterSalutation());
    model.put(
        "info",
        List.of(
            new Row("Datum", DAY.format(letterDate)),
            new Row("Vertragsnummer", leaseNumber),
            new Row("Version", Integer.toString(period.getReleaseNumber()))));
    model.put("intro", fill(texts.get("settlement.letter.intro"), placeholders));
    model.put(
        "facts",
        List.of(
            new Row(
                "Objekt", propertyAddress + ", " + property.postalCode() + " " + property.city()),
            new Row("Einheit", unitsWithArea(data, lease, party.getUsagePeriod())),
            new Row(
                "Abrechnungszeitraum", range(period.getPeriod()) + " (" + periodDays + " Tage)"),
            new Row(
                "Ihre Nutzungsperiode",
                range(party.getUsagePeriod()) + " (" + party.getUsageDays() + " Tage)"),
            new Row("Ihr Kostenanteil", party.getCostShare().format()),
            new Row("Ihre Vorauszahlungen", party.getPrepaymentPaid().format())));
    model.put("resultLabel", resultLabel(party.getBalance()));
    model.put("resultAmount", party.getBalance().abs().format());
    model.put("resultText", resultText(party.getBalance(), property, placeholders));
    model.put("closing", texts.get("settlement.letter.closing"));
    model.put("signatory", property.signatory());

    model.put(
        "shareTitle", "Ihr Anteil in " + party.getUsageDays() + " von " + periodDays + " Tagen");
    model.put("groups", groups(data, lines));
    model.put("totalShare", party.getCostShare().format());
    model.put("keys", keys(data, lines));
    model.put("heating", heatingStatement(data.heating()));
    model.put("co2", co2Statement(data.co2()));
    return model;
  }

  // ---- page 1

  private LeaseDetails lease(PeriodData data, PartySettlement party) {
    LeaseDetails lease = data.leases().get(party.getLeaseId());
    if (lease == null) {
      throw new BusinessException(
          "Der Mietvertrag " + party.getLeaseId() + " gehört nicht mehr zu dieser Liegenschaft.");
    }
    return lease;
  }

  /** Whether the deletion run anonymized someone who is named in the party's letter (F-82). */
  boolean namesAnonymizedPerson(PartySettlement party) {
    return persons.findByIds(recipientIds(party)).stream().anyMatch(PersonSummary::anonymized);
  }

  private LetterRecipient recipient(PartySettlement party) {
    List<Long> personIds = recipientIds(party);
    if (personIds.isEmpty()) {
      throw new BusinessException(
          "Der Mietvertrag " + party.getLeaseId() + " hat im Nutzungszeitraum keine Mietpartei.");
    }
    return persons.letterRecipient(personIds);
  }

  /** All parties of the lease during the usage period, main tenants first (E-18). */
  private List<Long> recipientIds(PartySettlement party) {
    DateRange usage = party.getUsagePeriod();
    return leases.partiesOf(party.getLeaseId()).stream()
        .filter(p ->
            !p.validFrom().isAfter(usage.end())
                && (p.validTo() == null || !p.validTo().isBefore(usage.start())))
        .sorted(
            Comparator.comparing((LeasePartySummary p) -> p.role() != PartyRole.MAIN_TENANT)
                .thenComparing(LeasePartySummary::validFrom))
        .map(LeasePartySummary::personId)
        .distinct()
        .toList();
  }

  private static List<RentalUnitSummary> units(
      PeriodData data, LeaseDetails lease, DateRange usage) {
    return lease.leaseUnits().stream()
        .filter(u -> u.active().overlaps(usage))
        .map(u -> data.units().get(u.rentalUnitId()))
        .filter(Objects::nonNull)
        .distinct()
        .toList();
  }

  private static String unitCodes(PeriodData data, LeaseDetails lease, DateRange usage) {
    String codes =
        units(data, lease, usage).stream()
            .map(RentalUnitSummary::code)
            .collect(Collectors.joining(", "));
    return codes.isEmpty() ? "–" : codes;
  }

  /** "EG_R (79 m²)"; units without living area (e.g. a garage) only with their code. */
  private static String unitsWithArea(PeriodData data, LeaseDetails lease, DateRange usage) {
    String text =
        units(data, lease, usage).stream()
            .map(u ->
                u.livingArea() == null || u.livingArea().signum() == 0
                    ? u.code()
                    : u.code() + " (" + decimal(u.livingArea(), 0, 2) + " m²)")
            .collect(Collectors.joining(", "));
    return text.isEmpty() ? "–" : text;
  }

  private static String sender(PropertyData property) {
    if (property.sender() != null) {
      return property.sender();
    }
    String name = property.landlord() != null ? property.landlord() : property.name();
    return name
        + ", "
        + property.street()
        + " "
        + property.houseNumber()
        + ", "
        + property.postalCode()
        + " "
        + property.city();
  }

  /** R-11: positive is a credit, negative an amount due, 0 is settled. */
  static String resultLabel(Money balance) {
    if (balance.isPositive()) {
      return "Guthaben";
    }
    return balance.isNegative() ? "Nachzahlung" : "Ausgeglichen";
  }

  private String resultText(
      Money balance, PropertyData property, Map<String, String> placeholders) {
    if (balance.isPositive()) {
      return fill(texts.get("settlement.letter.result-credit"), placeholders);
    }
    if (balance.isZero()) {
      return fill(texts.get("settlement.letter.result-balanced"), placeholders);
    }
    // T-14: an amount due names the rent account of the property.
    if (property.bankAccountIban() == null || property.bankAccountBic() == null) {
      throw new BusinessException(
          "Für die Liegenschaft „"
              + property.name()
              + "“ ist keine vollständige Bankverbindung des Mietkontos (IBAN und BIC)"
              + " hinterlegt. Ohne sie kann das Schreiben mit Nachzahlung nicht erstellt werden.");
    }
    Map<String, String> withAccount = new LinkedHashMap<>(placeholders);
    withAccount.put("IBAN", Iban.format(property.bankAccountIban()));
    withAccount.put("BIC", property.bankAccountBic());
    return fill(texts.get("settlement.letter.result-amount-due"), withAccount);
  }

  /** Replaces {Name} placeholders (E-19); unknown ones stay as they are. */
  static String fill(String text, Map<String, String> placeholders) {
    String result = text;
    for (Map.Entry<String, String> p : placeholders.entrySet()) {
      result = result.replace("{" + p.getKey() + "}", p.getValue());
    }
    return result;
  }

  /** "01.01.–31.12.2025", or with both years if the range crosses a year. */
  static String range(DateRange range) {
    LocalDate start = range.start();
    LocalDate end = range.end();
    String from = start.getYear() == end.getYear() ? DAY_MONTH.format(start) : DAY.format(start);
    return from + "–" + DAY.format(end);
  }

  // ---- page 2

  /** A line of the allocation table. */
  record Line(
      String name,
      String key,
      String totalAmount,
      String totalUnits,
      String partyUnits,
      String share) {}

  /** A cost group of the allocation table with its lines. */
  record Group(String name, List<Line> lines) {}

  /** A label and a value. */
  record Row(String label, String value) {}

  private List<Group> groups(PeriodData data, List<SettlementLine> lines) {
    Map<String, List<Line>> groups = new LinkedHashMap<>();
    lines.stream()
        .sorted(Comparator.comparing((SettlementLine l) -> order(data, l)))
        .forEach(
            l -> groups.computeIfAbsent(group(data, l), g -> new ArrayList<>()).add(line(data, l)));
    return groups.entrySet().stream().map(e -> new Group(e.getKey(), e.getValue())).toList();
  }

  /** Cost items by § 2 BetrKV number and name, then heating, then CO2 (spec order of the Excel). */
  private static String order(PeriodData data, SettlementLine line) {
    return switch (line.getLineKind()) {
      case COST_ITEM -> {
        CostItemSummary item = data.costItems().get(line.getCostItemId());
        int number = item == null || item.betrkvNumber() == null ? 99 : item.betrkvNumber();
        yield "1-%02d-%s-%d"
            .formatted(number, item == null ? "" : item.name(), line.getCostItemId());
      }
      case HEATING_BASE -> "2-1";
      case HEATING_CONSUMPTION -> "2-2";
      case CO2_BASE -> "3-1";
      case CO2_CONSUMPTION -> "3-2";
    };
  }

  private static String group(PeriodData data, SettlementLine line) {
    return switch (line.getLineKind()) {
      case COST_ITEM -> {
        CostItemSummary item = data.costItems().get(line.getCostItemId());
        yield item == null || item.costGroup() == null ? OTHER_GROUP : item.costGroup();
      }
      case HEATING_BASE, HEATING_CONSUMPTION -> HEATING_GROUP;
      case CO2_BASE, CO2_CONSUMPTION -> CO2_GROUP;
    };
  }

  private static Line line(PeriodData data, SettlementLine line) {
    String name;
    Money total;
    String key = line.getKeyCode();
    BigDecimal v = data.heating() == null ? null : data.heating().heatingConsumptionShare();
    switch (line.getLineKind()) {
      case COST_ITEM -> {
        CostItemSummary item = data.costItems().get(line.getCostItemId());
        name = item == null ? "Kostenposition " + line.getCostItemId() : item.name();
        total = item == null ? null : item.allocationAmount();
        if (key == null && item != null) {
          key = item.allocationKeyCode();
        }
      }
      case HEATING_BASE -> {
        name = "Grundkosten" + percentSuffix(v == null ? null : hundred().subtract(v));
        total = data.heating() == null ? null : data.heating().baseCosts();
      }
      case HEATING_CONSUMPTION -> {
        name = "Verbrauchskosten" + percentSuffix(v);
        total = data.heating() == null ? null : data.heating().consumptionCosts();
      }
      case CO2_BASE -> {
        name = "CO2 Grundanteil" + percentSuffix(v == null ? null : hundred().subtract(v));
        total = co2Part(data, v == null ? null : hundred().subtract(v));
      }
      case CO2_CONSUMPTION -> {
        name = "CO2 Verbrauchsanteil" + percentSuffix(v);
        total = co2Part(data, v);
      }
      default -> throw new IllegalStateException("unknown line kind " + line.getLineKind());
    }
    return new Line(
        name,
        key == null ? "–" : key,
        total == null ? "–" : total.format(),
        decimal(line.getTotalUnits(), 2, 2),
        decimal(line.getPartyUnits(), 2, 2),
        Money.of(line.getShareAmount()).format());
  }

  private static Money co2Part(PeriodData data, BigDecimal percent) {
    if (data.co2() == null || percent == null) {
      return null;
    }
    return data.co2().tenantShare().times(percent.movePointLeft(2));
  }

  private static BigDecimal hundred() {
    return BigDecimal.valueOf(100);
  }

  private static String percentSuffix(BigDecimal percent) {
    return percent == null ? "" : " (" + decimal(percent, 0, 2) + " %)";
  }

  /**
   * The keys used in the letter with their names and how their units are calculated: name and
   * description as maintained for the key (E-19), the fixed text of its method if it has none.
   */
  private static List<Row> keys(PeriodData data, List<SettlementLine> lines) {
    Map<String, String> keys = new LinkedHashMap<>();
    lines.stream()
        .sorted(Comparator.comparing((SettlementLine l) -> order(data, l)))
        .forEach(l -> {
          if (l.getLineKind() == CostShareKind.COST_ITEM) {
            CostItemSummary item = data.costItems().get(l.getCostItemId());
            if (item != null) {
              String code = l.getKeyCode() != null ? l.getKeyCode() : item.allocationKeyCode();
              keys.computeIfAbsent(
                  code,
                  c ->
                      explain(
                          data.allocationKeys().get(c),
                          item.allocationKeyName(),
                          item.allocationMethod()));
            }
          } else if (l.getKeyCode() != null) {
            AllocationMethod method = method(data, l.getLineKind());
            keys.computeIfAbsent(
                l.getKeyCode(), c -> explain(data.allocationKeys().get(c), null, method));
          }
        });
    return keys.entrySet().stream().map(e -> new Row(e.getKey(), e.getValue())).toList();
  }

  private static AllocationMethod method(PeriodData data, CostShareKind kind) {
    return switch (kind) {
      case HEATING_CONSUMPTION, CO2_CONSUMPTION -> AllocationMethod.WVZ;
      case HEATING_BASE, CO2_BASE ->
          data.heating() == null ? null : data.heating().baseCostAllocationKey();
      case COST_ITEM -> null;
    };
  }

  /**
   * The explanation of one key.
   *
   * @param key the maintained key, null if there is none with this code
   * @param itemKeyName the key name stored with the cost item, null for heating and CO2 lines
   * @param method the allocation method, for the fallback text
   */
  private static String explain(
      AllocationKeySummary key, String itemKeyName, AllocationMethod method) {
    String name = key != null ? key.name() : itemKeyName;
    String how =
        key != null && key.description() != null && !key.description().isBlank()
            ? key.description().strip()
            : method == null ? null : KEY_EXPLANATIONS.get(method);
    if (name == null) {
      return how == null ? "" : how;
    }
    return how == null ? name : name + ": " + how;
  }

  /** The heating statement (Heizkostenausweis, F-45), or null without heating costs. */
  private static List<Row> heatingStatement(HeatingCostSplit h) {
    if (h == null) {
      return null;
    }
    BigDecimal v = h.heatingConsumptionShare();
    return List.of(
        new Row("Brennstoffkosten", h.fuelCosts().format()),
        new Row("Heiznebenkosten", h.heatingAncillaryCosts().format()),
        new Row("Heizkosten gesamt", h.heatingCosts().format()),
        new Row(
            "davon Grundkosten ("
                + decimal(hundred().subtract(v), 0, 2)
                + " %, Schlüssel "
                + h.baseCostAllocationKey().name()
                + ")",
            h.baseCosts().format()),
        new Row(
            "davon Verbrauchskosten (" + decimal(v, 0, 2) + " %, Schlüssel WVZ)",
            h.consumptionCosts().format()));
  }

  /** The CO2 statement with the landlord's share shown separately (R-09, E-07). */
  private static List<Row> co2Statement(Co2CostSplit c) {
    if (c == null) {
      return null;
    }
    return List.of(
        new Row("CO2-Kosten gesamt", c.amount().format()),
        new Row("CO2-Ausstoß", decimal(c.emissionsKg(), 0, 2) + " kg"),
        new Row(
            "CO2-Ausstoß je m² Wohnfläche und Jahr", decimal(c.specificEmissions(), 1, 2) + " kg"),
        new Row(
            "Anteil Vermieter (" + decimal(c.landlordSharePercent(), 0, 2) + " %)",
            c.landlordShare().format()),
        new Row(
            "Anteil Mieter (" + decimal(hundred().subtract(c.landlordSharePercent()), 0, 2) + " %)",
            c.tenantShare().format()));
  }

  /** German number with grouping, e.g. "28.835,00". */
  static String decimal(BigDecimal value, int minFraction, int maxFraction) {
    DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(GERMAN));
    format.setMinimumFractionDigits(minFraction);
    format.setMaximumFractionDigits(maxFraction);
    format.setRoundingMode(RoundingMode.HALF_UP);
    return format.format(value);
  }
}
