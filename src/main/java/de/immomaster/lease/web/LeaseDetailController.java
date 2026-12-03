package de.immomaster.lease.web;

import static de.immomaster.lease.web.OccupancyController.GERMAN_DATE;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.lease.ConditionChangeData;
import de.immomaster.lease.ConditionChangeReason;
import de.immomaster.lease.ConditionChangeService;
import de.immomaster.lease.ConditionPeriodDetails;
import de.immomaster.lease.DepositAboveLimitException;
import de.immomaster.lease.DepositData;
import de.immomaster.lease.DepositDetails;
import de.immomaster.lease.DepositService;
import de.immomaster.lease.DepositType;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseStatus;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.RentComponentType;
import de.immomaster.lease.TerminationService;
import de.immomaster.lease.internal.LeaseVersionQuery;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Lease detail page with the current conditions and their history (F-11), the deposit (F-14), the
 * form "Änderung ab Datum" (UC-05) and the deposit form (F-14, UC-04 step 6). The page is read-only
 * for management; changes are for ADMIN and CLERK.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class LeaseDetailController {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  static final Map<LeaseType, String> LEASE_TYPE_LABELS =
      Map.of(
          LeaseType.RESIDENTIAL, "Wohnraummietvertrag",
          LeaseType.GARAGE_PARKING, "Garagen-/Stellplatzmietvertrag");
  static final Map<DepositType, String> DEPOSIT_TYPE_LABELS =
      Map.of(
          DepositType.CASH, "Barkaution",
          DepositType.DEPOSIT_ACCOUNT, "Kautionskonto",
          DepositType.GUARANTEE, "Bürgschaft");
  static final Map<LeaseStatus, String> STATUS_LABELS =
      Map.of(
          LeaseStatus.DRAFT, "Entwurf",
          LeaseStatus.FUTURE, "zukünftig",
          LeaseStatus.ACTIVE, "aktiv",
          LeaseStatus.TERMINATED, "gekündigt",
          LeaseStatus.ENDED, "beendet",
          LeaseStatus.ANONYMIZED, "anonymisiert");
  static final Map<PartyRole, String> ROLE_LABELS =
      Map.of(PartyRole.MAIN_TENANT, "Hauptmieter", PartyRole.CO_TENANT, "Mitmieter");

  private final LeaseService leases;
  private final ConditionChangeService changes;
  private final DepositService deposits;
  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final PersonService persons;
  private final LeaseVersionQuery versions;
  private final TerminationService terminations;
  private final Clock clock;

  LeaseDetailController(
      LeaseService leases,
      ConditionChangeService changes,
      DepositService deposits,
      PropertyService properties,
      RentalUnitService rentalUnits,
      PersonService persons,
      LeaseVersionQuery versions,
      TerminationService terminations,
      ObjectProvider<Clock> clock) {
    this.leases = leases;
    this.changes = changes;
    this.deposits = deposits;
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.versions = versions;
    this.terminations = terminations;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/leases/{leaseId}")
  String detail(@PathVariable long leaseId, Model model) {
    LeaseSummary lease = lease(leaseId);
    List<ConditionPeriodDetails> history = leases.conditionHistory(leaseId);
    Map<Long, String> unitLabels = addLeaseHeader(model, lease);
    ConditionPeriodDetails current = periodOn(history, today(lease));
    model.addAttribute("current", current == null ? null : PeriodView.of(current, unitLabels));
    model.addAttribute(
        "history", history.reversed().stream().map(p -> PeriodView.of(p, unitLabels)).toList());
    model.addAttribute("deposit", deposits.deposit(leaseId).map(DepositView::of).orElse(null));
    model.addAttribute("depositEditable", deposits.depositEditable(leaseId));
    addStatus(model, leaseId);
    return "lease/detail";
  }

  /** The status today (spec 2.3.3) and the termination, if any (F-13). */
  private void addStatus(Model model, long leaseId) {
    LeaseStatus status =
        terminations.statusOf(leaseId, LocalDate.now(clock)).orElse(LeaseStatus.DRAFT);
    model.addAttribute("status", STATUS_LABELS.get(status));
    model.addAttribute(
        "terminable", status != LeaseStatus.DRAFT && status != LeaseStatus.ANONYMIZED);
    model.addAttribute(
        "termination",
        terminations
            .terminationOf(leaseId)
            .map(t ->
                "durch "
                    + LeaseTerminationController.PARTY_LABELS.get(t.terminatedBy())
                    + ", Zugang am "
                    + t.receivedOn().format(GERMAN_DATE)
                    + ", zum "
                    + t.endDate().format(GERMAN_DATE))
            .orElse(null));
  }

  @GetMapping("/leases/{leaseId}/deposit")
  @PreAuthorize(WRITE_ROLES)
  String editDeposit(@PathVariable long leaseId, Model model) {
    LeaseSummary lease = depositEditable(leaseId);
    long version = version(leaseId);
    DepositForm form =
        deposits
            .deposit(leaseId)
            .map(d -> DepositForm.of(d, version))
            .orElseGet(() -> DepositForm.empty(version));
    return renderDepositForm(model, lease, form);
  }

  @PostMapping("/leases/{leaseId}/deposit")
  @PreAuthorize(WRITE_ROLES)
  String saveDeposit(
      @PathVariable long leaseId,
      @ModelAttribute("form") DepositForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = depositEditable(leaseId);
    DepositData data = form.toData(binding);
    if (data == null) {
      model.addAttribute("error", "Bitte die markierten Felder prüfen.");
      return renderDepositForm(model, lease, form);
    }
    LeaseSaveResult result;
    try {
      result = deposits.saveDeposit(leaseId, form.getVersion(), data);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return renderDepositForm(model, lease, form);
    } catch (DepositAboveLimitException e) {
      // BR-05: the reason field gets the message; with a reason the next save goes through.
      binding.rejectValue("excessReason", "required", e.getMessage());
      model.addAttribute("error", e.getMessage());
      return renderDepositForm(model, lease, form);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderDepositForm(model, lease, form);
    }
    redirect.addFlashAttribute("success", "Kaution gespeichert.");
    if (!result.warnings().isEmpty()) {
      redirect.addFlashAttribute("warnings", result.warnings());
    }
    return "redirect:/leases/" + leaseId;
  }

  private String renderDepositForm(Model model, LeaseSummary lease, DepositForm form) {
    addLeaseHeader(model, lease);
    form.addFreeRows();
    model.addAttribute("form", form);
    Map<String, String> types = new LinkedHashMap<>();
    for (DepositType type : DepositType.values()) {
      types.put(type.name(), DEPOSIT_TYPE_LABELS.get(type));
    }
    model.addAttribute("depositTypes", types);
    model.addAttribute(
        "depositLimit", deposits.depositLimit(lease.id()).map(Money::format).orElse(null));
    return "lease/deposit";
  }

  @GetMapping("/leases/{leaseId}/conditions/new")
  @PreAuthorize(WRITE_ROLES)
  String newChange(
      @PathVariable long leaseId, @RequestParam(required = false) String validFrom, Model model) {
    LeaseSummary lease = changeable(leaseId);
    LocalDate chosen = ConditionChangeForm.date(validFrom);
    LocalDate day = chosen != null && lease.term().contains(chosen) ? chosen : today(lease);
    ConditionPeriodDetails period = periodOn(leases.conditionHistory(leaseId), day);
    if (period == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    if (chosen != null && !chosen.equals(day)) {
      model.addAttribute(
          "dateHint",
          "Das Datum liegt außerhalb der Vertragslaufzeit. Gezeigt werden die Konditionen vom "
              + day.format(GERMAN_DATE)
              + ".");
    }
    return renderForm(model, lease, ConditionChangeForm.of(period, version(leaseId), day));
  }

  @PostMapping("/leases/{leaseId}/conditions")
  @PreAuthorize(WRITE_ROLES)
  String saveChange(
      @PathVariable long leaseId,
      @ModelAttribute("form") ConditionChangeForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = changeable(leaseId);
    ConditionChangeData data = form.toData(binding);
    if (data == null) {
      model.addAttribute("error", "Bitte die markierten Felder prüfen.");
      return renderForm(model, lease, form);
    }
    LeaseSaveResult result;
    try {
      result = changes.changeConditions(leaseId, form.getVersion(), data);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return renderForm(model, lease, form);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderForm(model, lease, form);
    }
    redirect.addFlashAttribute(
        "success", "Konditionen ab " + data.validFrom().format(GERMAN_DATE) + " gespeichert.");
    if (!result.warnings().isEmpty()) {
      redirect.addFlashAttribute("warnings", result.warnings());
    }
    return "redirect:/leases/" + leaseId;
  }

  private String renderForm(Model model, LeaseSummary lease, ConditionChangeForm form) {
    Map<Long, String> unitLabels = addLeaseHeader(model, lease);
    // Additional rent only for units still rented from the chosen day (or already filled in).
    LocalDate day = form.validFromDate();
    model.addAttribute("validFromText", day == null ? "–" : day.format(GERMAN_DATE));
    Map<Long, String> formUnits = new LinkedHashMap<>();
    @SuppressWarnings("unchecked")
    Map<Long, DateRange> active = (Map<Long, DateRange>) model.getAttribute("unitRanges");
    unitLabels.forEach((id, label) -> {
      DateRange range = active.get(id);
      boolean current = day == null || range.end() == null || !range.end().isBefore(day);
      if (current || form.getAdditionalRents().containsKey(id)) {
        formUnits.put(id, label);
      }
    });
    model.addAttribute("form", form);
    model.addAttribute("reasons", ConditionChangeReason.values());
    model.addAttribute("unitLabels", formUnits);
    return "lease/condition-change";
  }

  /** Adds the lease, property, tenants and units to the model; returns the unit labels by ID. */
  private Map<Long, String> addLeaseHeader(Model model, LeaseSummary lease) {
    List<LeaseUnitSummary> units = List.of();
    List<LeasePartySummary> parties = leases.partiesOf(lease.id());
    if (!lease.draft() && lease.propertyId() != null) {
      units =
          leases.leaseDetailsOfProperty(lease.propertyId(), lease.term()).stream()
              .filter(d -> d.lease().id() == lease.id())
              .findFirst()
              .map(LeaseDetails::leaseUnits)
              .orElse(List.of());
    }
    Map<Long, RentalUnitSummary> rental =
        rentalUnits.findByIds(units.stream().map(LeaseUnitSummary::rentalUnitId).toList()).stream()
            .collect(Collectors.toMap(RentalUnitSummary::id, Function.identity()));
    Map<Long, String> unitLabels =
        units.stream()
            .collect(
                Collectors.toMap(
                    LeaseUnitSummary::leaseUnitId,
                    u ->
                        rental.containsKey(u.rentalUnitId())
                            ? rental.get(u.rentalUnitId()).code()
                            : "Einheit " + u.rentalUnitId(),
                    (a, b) -> a,
                    LinkedHashMap::new));
    Map<Long, String> names =
        persons.findByIds(parties.stream().map(LeasePartySummary::personId).toList()).stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));

    model.addAttribute(
        "unitRanges",
        units.stream()
            .collect(Collectors.toMap(LeaseUnitSummary::leaseUnitId, LeaseUnitSummary::active)));
    model.addAttribute("lease", lease);
    model.addAttribute("leaseType", LEASE_TYPE_LABELS.get(lease.leaseType()));
    model.addAttribute("term", period(lease.term()));
    model.addAttribute(
        "propertyName",
        lease.propertyId() == null
            ? null
            : properties.findById(lease.propertyId()).map(PropertySummary::name).orElse(null));
    model.addAttribute(
        "tenants",
        parties.stream()
            .map(p ->
                names.getOrDefault(p.personId(), "Person " + p.personId())
                    + " ("
                    + ROLE_LABELS.get(p.role())
                    + ", "
                    + period(p.validity())
                    + ")")
            .toList());
    model.addAttribute(
        "units",
        units.stream()
            .map(u -> unitLabels.get(u.leaseUnitId()) + " (" + period(u.active()) + ")")
            .toList());
    return unitLabels;
  }

  private LeaseSummary lease(long leaseId) {
    return leases
        .findById(leaseId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  /** Drafts are changed in the wizard (F-10); the change form is for active leases only. */
  private LeaseSummary changeable(long leaseId) {
    LeaseSummary lease = lease(leaseId);
    if (lease.draft()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return lease;
  }

  /** Drafts and anonymized leases have no deposit form (F-14, F-82). */
  private LeaseSummary depositEditable(long leaseId) {
    LeaseSummary lease = changeable(leaseId);
    if (!deposits.depositEditable(leaseId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return lease;
  }

  private long version(long leaseId) {
    return versions.versionOf(leaseId);
  }

  /** Today, moved into the lease term (a future lease shows its first, an ended one its last). */
  private LocalDate today(LeaseSummary lease) {
    LocalDate today = LocalDate.now(clock);
    if (today.isBefore(lease.startDate())) {
      return lease.startDate();
    }
    if (lease.endDate() != null && today.isAfter(lease.endDate())) {
      return lease.endDate();
    }
    return today;
  }

  private static ConditionPeriodDetails periodOn(
      List<ConditionPeriodDetails> history, LocalDate day) {
    return history.stream().filter(p -> p.valid().contains(day)).findFirst().orElse(null);
  }

  static String period(DateRange range) {
    return range.start().format(GERMAN_DATE)
        + " – "
        + (range.end() == null ? "unbefristet" : range.end().format(GERMAN_DATE));
  }

  static String euro(Money amount) {
    return euro(amount.amount());
  }

  static String euro(BigDecimal amount) {
    NumberFormat format = NumberFormat.getNumberInstance(Locale.GERMANY);
    format.setMinimumFractionDigits(2);
    format.setMaximumFractionDigits(2);
    return format.format(amount) + " €";
  }

  /** A condition period for the template. */
  record PeriodView(
      String period,
      String reason,
      int householdSize,
      String baseRent,
      List<String> additionalRents,
      List<String> prepayments,
      String totalPrepayment,
      String grossRent,
      String baseRentPerSquareMeter) {

    static PeriodView of(ConditionPeriodDetails p, Map<Long, String> unitLabels) {
      return new PeriodView(
          LeaseDetailController.period(p.valid()),
          p.changeReason() == null ? "Neuvertrag" : p.changeReason().label(),
          p.householdSize(),
          euro(p.baseRent()),
          p.additionalRents().entrySet().stream()
              .sorted(Map.Entry.comparingByKey())
              .map(e ->
                  unitLabels.getOrDefault(e.getKey(), "Einheit " + e.getKey())
                      + ": "
                      + euro(e.getValue()))
              .toList(),
          p.prepayments().entrySet().stream()
              .sorted(Map.Entry.comparingByKey())
              .map(e -> PREPAYMENT_LABELS.get(e.getKey()) + ": " + euro(e.getValue()))
              .toList(),
          euro(p.totalPrepayment()),
          euro(p.grossRent()),
          p.baseRentPerSquareMeter() == null ? "–" : euro(p.baseRentPerSquareMeter()));
    }
  }

  /** The deposit for the detail page (F-14). */
  record DepositView(
      String type,
      String amount,
      List<String> payments,
      String received,
      String refund,
      String offsetNote,
      String excessReason) {

    static DepositView of(DepositDetails d) {
      return new DepositView(
          DEPOSIT_TYPE_LABELS.get(d.depositType()),
          d.amount().format(),
          d.payments().stream()
              .map(p -> p.receivedOn().format(GERMAN_DATE) + ": " + p.amount().format())
              .toList(),
          d.received().format(),
          d.refundDate() == null
              ? null
              : d.refundAmount().format() + " am " + d.refundDate().format(GERMAN_DATE),
          d.offsetNote(),
          d.excessReason());
    }
  }

  static final Map<RentComponentType, String> PREPAYMENT_LABELS =
      Map.of(
          RentComponentType.PREPAYMENT_OPERATING, "Betriebskosten",
          RentComponentType.PREPAYMENT_HEATING, "Heizkosten",
          RentComponentType.PREPAYMENT_UTILITIES, "Hausstrom/Wasser");
}
