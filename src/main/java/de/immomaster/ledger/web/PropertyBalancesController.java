package de.immomaster.ledger.web;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.ledger.internal.PropertyBalanceRow;
import de.immomaster.ledger.internal.PropertyBalances;
import de.immomaster.ledger.web.PropertyBalancesView.Sort;
import de.immomaster.ledger.web.PropertyBalancesView.State;
import de.immomaster.masterdata.PropertySummary;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * Entry page "Mietkonten" with the properties, and the balances of a property's leases at a
 * reference date with filters, sorting and CSV export (F-23, R-14, spec 3.5). Read-only for all
 * three roles.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class PropertyBalancesController {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  private final PropertyBalances balances;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  PropertyBalancesController(
      PropertyBalances balances, ApplicationEventPublisher events, ObjectProvider<Clock> clock) {
    this.balances = balances;
    this.events = events;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/ledger")
  String index(Model model) {
    model.addAttribute("properties", balances.properties());
    return "ledger/index";
  }

  @GetMapping("/ledger/properties/{propertyId}")
  String list(
      @PathVariable long propertyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    PropertySummary property = property(propertyId);
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    State chosenState = State.parse(state);
    Sort sortBy = Sort.parse(sort);
    boolean ascending = sortBy.ascending(dir);
    int chosenPage = Math.max(0, page);
    List<PropertyBalanceRow> matching =
        PropertyBalancesView.filterAndSort(
            balances.balances(propertyId, date), chosenState, q, sortBy, ascending);

    model.addAttribute("property", property);
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", date.format(AccountStatementView.GERMAN_DATE));
    model.addAttribute("states", State.values());
    model.addAttribute("state", chosenState.param());
    model.addAttribute("q", q == null ? "" : q);
    model.addAttribute("sort", sortBy.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute("columns", PropertyBalancesView.columns(sortBy, ascending));
    model.addAttribute("rows", PropertyBalancesView.page(matching, chosenPage));
    model.addAttribute("totals", PropertyBalancesView.Totals.of(matching));
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PropertyBalancesView.PAGE_SIZE);
    model.addAttribute("total", matching.size());
    return "ledger/property-balances";
  }

  @GetMapping("/ledger/properties/{propertyId}/export")
  ResponseEntity<byte[]> export(
      @PathVariable long propertyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      Principal principal) {
    PropertySummary property = property(propertyId);
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    Sort sortBy = Sort.parse(sort);
    List<PropertyBalanceRow> matching =
        PropertyBalancesView.filterAndSort(
            balances.balances(propertyId, date),
            State.parse(state),
            q,
            sortBy,
            sortBy.ascending(dir));
    // F-81: exports of personal and financial data are logged with user and time.
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "PropertyBalances", propertyId, principal.getName())
            .withDetails(
                Map.of(
                    "referenceDate", date.toString(), "rows", Integer.toString(matching.size()))));
    return CsvDownload.of(
        "salden-" + propertyId + "-" + date + ".csv",
        PropertyBalancesView.csv(matching, property.name(), date));
  }

  private PropertySummary property(long propertyId) {
    return balances
        .property(propertyId)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Liegenschaft nicht gefunden"));
  }
}
