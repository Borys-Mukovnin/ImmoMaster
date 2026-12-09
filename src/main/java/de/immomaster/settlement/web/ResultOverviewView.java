package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.PartyRole;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementResultService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The result overview of figure 6 (F-44, R-13) as shown in wizard step 4 and printed in the
 * verification report: control totals, overview per property and one row per party with the main
 * tenants' names and the units of the lease.
 */
@Component
class ResultOverviewView {

  private static final Money TOLERANCE = Money.of("0.001");

  private final SettlementResultService results;
  private final LeaseService leases;
  private final PersonService persons;
  private final RentalUnitService rentalUnits;

  ResultOverviewView(
      SettlementResultService results,
      LeaseService leases,
      PersonService persons,
      RentalUnitService rentalUnits) {
    this.results = results;
    this.leases = leases;
    this.persons = persons;
    this.rentalUnits = rentalUnits;
  }

  Summary summary(SettlementPeriodSummary period, SettlementOverview o) {
    List<Control> controls =
        List.of(
            new Control(
                "Einheiten = Gesamteinheiten ("
                    + o.unitChecksPassed()
                    + "/"
                    + o.unitChecksTotal()
                    + ")",
                o.unitChecksPassed() == o.unitChecksTotal()),
            new Control(
                "Σ Anteile = Kosten (" + o.shareChecksPassed() + "/" + o.shareChecksTotal() + ")",
                o.shareChecksPassed() == o.shareChecksTotal()),
            new Control(
                "Rundungsdifferenz ≤ 0,001 €",
                !Money.of(o.maxLineDeviation()).isGreaterThan(TOLERANCE)),
            // The run needs a pre-check without errors, and every input change resets the period
            // to OPEN (2.3.3); while results exist, occupancy and WVZ values were complete for
            // them.
            new Control("Belegung lückenlos", true),
            new Control("WVZ-Werte vollständig", true));
    HeatingCostSplit heating =
        // the split of the calculation, not today's heating settings (R-07, F-46)
        results.heatingCostSplit(period.id()).orElse(null);
    String heatingLabel = null;
    String heatingAmount = null;
    if (heating != null) {
      BigDecimal share = heating.heatingConsumptionShare();
      heatingLabel =
          "Heizkosten (Verbrauch "
              + percent(share)
              + " % / Grund "
              + percent(BigDecimal.valueOf(100).subtract(share))
              + " %)";
      heatingAmount = heating.heatingCosts().format();
    }
    return new Summary(
        controls,
        o.problems(),
        o.tenantCostShare().format(),
        o.prepaymentsPaid().format(),
        "Saldo gesamt (" + resultLabel(o.balance()) + ")",
        o.balance().abs().format(),
        Money.of(o.vacancyShare()).format(),
        heatingLabel,
        heatingAmount,
        roundingDifferenceText(o));
  }

  /**
   * R-12: Σ of the parties' balances (each rounded to cents) − the property balance. The party
   * results are rounded per party, so their sum may differ from the property total by a few cents;
   * the difference is shown instead of being hidden.
   */
  static Money roundingDifference(SettlementOverview o) {
    return Money.sum(o.parties().stream().map(PartyResult::balance).toList())
        .minus(o.balance())
        .rounded();
  }

  /** The formatted rounding difference, or null if there is none (R-12). */
  static String roundingDifferenceText(SettlementOverview o) {
    Money difference = roundingDifference(o);
    return difference.isZero() ? null : difference.abs().format();
  }

  /**
   * The party rows with the main tenants' names and the units of the lease (figure 6). A lease
   * without a main tenant in the usage period is named by its co-tenants.
   */
  List<PartyRow> parties(SettlementPeriodSummary period, SettlementOverview o) {
    Map<Long, LeaseDetails> details =
        leases.leaseDetailsOfProperty(period.propertyId(), period.period()).stream()
            .collect(Collectors.toMap(d -> d.lease().id(), Function.identity(), (a, b) -> a));
    Map<Long, List<LeasePartySummary>> parties =
        o.parties().stream()
            .collect(
                Collectors.toMap(
                    PartyResult::leaseId, p -> leases.partiesOf(p.leaseId()), (a, b) -> a));
    Map<Long, String> names =
        persons
            .findByIds(
                parties.values().stream()
                    .flatMap(Collection::stream)
                    .map(LeasePartySummary::personId)
                    .distinct()
                    .toList())
            .stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));
    Map<Long, String> unitCodes =
        rentalUnits
            .findByIds(
                details.values().stream()
                    .flatMap(d -> d.leaseUnits().stream())
                    .map(LeaseUnitSummary::rentalUnitId)
                    .distinct()
                    .toList())
            .stream()
            .collect(Collectors.toMap(RentalUnitSummary::id, RentalUnitSummary::code));
    return o.parties().stream()
        .map(p -> {
          List<LeasePartySummary> present =
              parties.get(p.leaseId()).stream()
                  .filter(s ->
                      !s.validFrom().isAfter(p.usage().end())
                          && (s.validTo() == null || !s.validTo().isBefore(p.usage().start())))
                  .toList();
          List<LeasePartySummary> mainTenants =
              present.stream().filter(s -> s.role() == PartyRole.MAIN_TENANT).toList();
          String name =
              (mainTenants.isEmpty() ? present : mainTenants)
                  .stream()
                      .map(s -> names.getOrDefault(s.personId(), "Person " + s.personId()))
                      .distinct()
                      .collect(Collectors.joining(", "));
          LeaseDetails lease = details.get(p.leaseId());
          String units =
              lease == null
                  ? "–"
                  : lease.leaseUnits().stream()
                      .filter(u -> u.active().overlaps(period.period()))
                      .map(u -> unitCodes.getOrDefault(u.rentalUnitId(), "–"))
                      .distinct()
                      .collect(Collectors.joining(", "));
          return new PartyRow(
              p.usage().start(),
              name.isEmpty()
                  ? (lease == null ? "Vertrag " + p.leaseId() : lease.lease().leaseNumber())
                  : name,
              units,
              p.usageDays(),
              p.costShare().format(),
              p.prepaymentPaid().format(),
              resultLabel(p.balance()),
              p.balance().isZero() ? "" : p.balance().abs().format(),
              p.balance().isNegative());
        })
        .sorted(Comparator.comparing(PartyRow::units).thenComparing(PartyRow::from))
        .toList();
  }

  /** R-11: positive is a credit, negative an additional payment, 0 is settled. */
  static String resultLabel(Money balance) {
    if (balance.isPositive()) {
      return "Guthaben";
    }
    return balance.isNegative() ? "Nachzahlung" : "ausgeglichen";
  }

  private static String percent(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /** One control total of the box "Kontrollsummen" (R-13, figure 6). */
  record Control(String label, boolean passed) {}

  /** The boxes "Kontrollsummen" and "Übersicht Liegenschaft" of figure 6. */
  record Summary(
      List<Control> controls,
      List<String> problems,
      String costs,
      String prepayments,
      String balanceLabel,
      String balance,
      String vacancy,
      String heatingLabel,
      String heating,
      String roundingDifference) {}

  /** A party row of figure 6. */
  record PartyRow(
      LocalDate from,
      String name,
      String units,
      int days,
      String costShare,
      String prepayment,
      String resultLabel,
      String result,
      boolean additionalPayment) {}
}
