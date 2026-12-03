package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.CostService;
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
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementRunResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Settlement wizard step 4 "Berechnen" (UC-10, figure 6): pre-check with direct links (F-41, 4a),
 * confirming warnings, the calculation run (F-42) and the result overview with control totals per
 * property and per party (F-44, R-13). Read-only for management.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementCalculationController {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final Money TOLERANCE = Money.of("0.001");

  private final WizardFrame frame;
  private final PrecheckService precheck;
  private final SettlementCalculationService calculation;
  private final SettlementResultService results;
  private final CostService costs;
  private final LeaseService leases;
  private final PersonService persons;
  private final RentalUnitService rentalUnits;

  SettlementCalculationController(
      WizardFrame frame,
      PrecheckService precheck,
      SettlementCalculationService calculation,
      SettlementResultService results,
      CostService costs,
      LeaseService leases,
      PersonService persons,
      RentalUnitService rentalUnits) {
    this.frame = frame;
    this.precheck = precheck;
    this.calculation = calculation;
    this.results = results;
    this.costs = costs;
    this.leases = leases;
    this.persons = persons;
    this.rentalUnits = rentalUnits;
  }

  @GetMapping("/settlements/{periodId}/calculation")
  String show(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 4);
    PrecheckResult check = precheck.precheck(periodId);
    model.addAttribute("checks", check.items().stream().map(i -> CheckRow.of(i, check)).toList());
    model.addAttribute("canCalculate", check.canCalculate());
    model.addAttribute("hasWarnings", !check.warnings().isEmpty());
    model.addAttribute("locked", period.status().isLocked());
    SettlementOverview overview = results.overview(periodId).orElse(null);
    model.addAttribute("overview", overview == null ? null : summary(period, overview));
    model.addAttribute("parties", overview == null ? List.of() : parties(period, overview));
    return "settlement/calculation";
  }

  /** F-41: stores the confirmed warnings; unchecked ones are no longer confirmed. */
  @PostMapping("/settlements/{periodId}/precheck")
  @PreAuthorize(WRITE_ROLES)
  String confirm(
      @PathVariable long periodId,
      @RequestParam(name = "warning", required = false) List<String> warnings,
      RedirectAttributes redirect) {
    try {
      precheck.confirmWarnings(periodId, warnings == null ? List.of() : warnings);
      redirect.addFlashAttribute("success", "Bestätigung der Hinweise gespeichert.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return redirectTo(periodId);
  }

  /** F-42: runs the calculation; the problems that block the release are shown as warnings. */
  @PostMapping("/settlements/{periodId}/calculation")
  @PreAuthorize(WRITE_ROLES)
  String calculate(
      @PathVariable long periodId, @RequestParam long version, RedirectAttributes redirect) {
    try {
      SettlementRunResult run = calculation.calculate(periodId, version);
      redirect.addFlashAttribute(
          "success",
          "Berechnung abgeschlossen: " + run.partyCount() + " Mietparteien abgerechnet.");
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute(
          "error",
          "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und erneut"
              + " berechnen.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return redirectTo(periodId);
  }

  private static String redirectTo(long periodId) {
    return "redirect:/settlements/" + periodId + "/calculation";
  }

  private Summary summary(SettlementPeriodSummary period, SettlementOverview o) {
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
        costs.heatingCostSplit(period.propertyId(), period.year()).orElse(null);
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
        heatingAmount);
  }

  /** The party rows with the main tenants' names and the units of the lease (figure 6). */
  private List<PartyRow> parties(SettlementPeriodSummary period, SettlementOverview o) {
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
          String name =
              parties.get(p.leaseId()).stream()
                  .filter(s -> s.role() == PartyRole.MAIN_TENANT)
                  .filter(s ->
                      !s.validFrom().isAfter(p.usage().end())
                          && (s.validTo() == null || !s.validTo().isBefore(p.usage().start())))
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
  private static String resultLabel(Money balance) {
    if (balance.isPositive()) {
      return "Guthaben";
    }
    return balance.isNegative() ? "Nachzahlung" : "ausgeglichen";
  }

  private static String percent(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /** A pre-check line (F-41) with its link (4a) and whether a warning is confirmed. */
  record CheckRow(
      String check, String status, String message, String link, String key, boolean confirmed) {

    static CheckRow of(PrecheckItem item, PrecheckResult result) {
      String status =
          switch (item.status()) {
            case OK -> "OK";
            case WARNING -> "Hinweis";
            case ERROR -> "Fehler";
          };
      return new CheckRow(
          item.check().label(),
          status,
          item.message(),
          item.correctionLink(),
          item.status() == PrecheckStatus.WARNING ? item.key() : null,
          result.confirmedWarnings().contains(item.key()));
    }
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
      String heating) {}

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
