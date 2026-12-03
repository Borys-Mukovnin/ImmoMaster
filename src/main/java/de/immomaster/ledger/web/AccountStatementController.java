package de.immomaster.ledger.web;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.ledger.internal.AccountStatementData;
import de.immomaster.ledger.internal.AccountStatementQuery;
import de.immomaster.ledger.web.AccountStatementView.Journal;
import de.immomaster.ledger.web.AccountStatementView.Side;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * Account statement of a lease (F-23, figure 8): journal, lines per month and component with
 * arrears at the reference date (R-14), payments with their allocation, and CSV export. Read-only
 * for all three roles; IBANs are masked (spec 3.3.1).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class AccountStatementController {

  static final List<String> TABS = List.of("kontoauszug", "sollstellungen", "zahlungen");
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private final AccountStatementQuery query;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  AccountStatementController(
      AccountStatementQuery query, ApplicationEventPublisher events, ObjectProvider<Clock> clock) {
    this.query = query;
    this.events = events;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/ledger/leases/{leaseId}")
  String statement(
      @PathVariable long leaseId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) String side,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) String tab,
      @RequestParam(defaultValue = "1") int page,
      Model model) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    AccountStatementData data = load(leaseId, date);
    Period period = period(from, to, date);
    Side chosenSide = Side.parse(side);
    String chosenTab = tab != null && TABS.contains(tab) ? tab : TABS.getFirst();

    model.addAttribute("leaseId", leaseId);
    model.addAttribute("lease", data.lease());
    model.addAttribute("title", title(data));
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", date.format(AccountStatementView.GERMAN_DATE));
    model.addAttribute("from", period.from());
    model.addAttribute("to", period.to());
    model.addAttribute(
        "periodText",
        period.from().format(AccountStatementView.GERMAN_DATE)
            + " – "
            + period.to().format(AccountStatementView.GERMAN_DATE));
    model.addAttribute("periodError", period.error());
    model.addAttribute("side", chosenSide.param());
    model.addAttribute("q", q == null ? "" : q);
    model.addAttribute("tab", chosenTab);

    Journal journal =
        AccountStatementView.filter(
            AccountStatementView.journal(data), period.from(), period.to(), chosenSide, q, page);
    model.addAttribute("journal", journal);
    var lines = AccountStatementView.linesIn(data.lines(), period.from(), period.to());
    model.addAttribute("lines", AccountStatementView.lineRows(lines));
    model.addAttribute("lineTotals", AccountStatementView.lineTotals(lines));
    model.addAttribute(
        "payments", AccountStatementView.paymentRows(data, period.from(), period.to()));

    model.addAttribute(
        "balance", AccountStatementView.signed(AccountStatementView.balance(data.balance())));
    model.addAttribute("balanceState", AccountStatementView.balanceState(data.balance()));
    model.addAttribute("balanceCss", AccountStatementView.balanceCss(data.balance()));
    model.addAttribute("conditions", AccountStatementView.conditions(data.components()));
    model.addAttribute("grossRent", AccountStatementView.grossRent(data.components()));
    model.addAttribute("status", AccountStatementView.leaseStatus(data.lease(), date));
    model.addAttribute("partyCount", data.partyNames().size());
    model.addAttribute("payerIban", AccountStatementView.payerIban(data.payerIban()));
    model.addAttribute(
        "allocationNote", AccountStatementView.allocationNote(data.allocationOrder()));
    return "ledger/account-statement";
  }

  @GetMapping("/ledger/leases/{leaseId}/export")
  ResponseEntity<byte[]> export(
      @PathVariable long leaseId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) String side,
      @RequestParam(required = false) String q,
      Principal principal) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    AccountStatementData data = load(leaseId, date);
    Period period = period(from, to, date);
    Journal journal =
        AccountStatementView.filter(
            AccountStatementView.journal(data), period.from(), period.to(), Side.parse(side), q, 1);
    // F-81: exports of personal and financial data are logged with user and time.
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "AccountStatement", leaseId, principal.getName())
            .withDetails(
                Map.of(
                    "from", period.from().toString(),
                    "to", period.to().toString(),
                    "rows", Integer.toString(journal.totalRows()))));
    byte[] body =
        AccountStatementView.csv(journal.matching(), title(data), period.from(), period.to())
            .getBytes(StandardCharsets.UTF_8);
    byte[] withBom = new byte[UTF8_BOM.length + body.length];
    System.arraycopy(UTF8_BOM, 0, withBom, 0, UTF8_BOM.length);
    System.arraycopy(body, 0, withBom, UTF8_BOM.length, body.length);
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("kontoauszug-" + data.lease().leaseNumber() + ".csv")
                .build()
                .toString())
        .body(withBom);
  }

  private AccountStatementData load(long leaseId, LocalDate date) {
    return query
        .statement(leaseId, date)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mietvertrag nicht gefunden"));
  }

  /** "Mieter4" or "Mieter4, Mieterin5"; the lease number if no party is recorded. */
  private static String title(AccountStatementData data) {
    return data.partyNames().isEmpty()
        ? data.lease().leaseNumber()
        : String.join(", ", data.partyNames());
  }

  /** The chosen period; default and fallback: the reference date's year up to that date. */
  private static Period period(LocalDate from, LocalDate to, LocalDate referenceDate) {
    LocalDate defaultFrom = referenceDate.withDayOfYear(1);
    LocalDate start = from != null ? from : defaultFrom;
    LocalDate end = to != null ? to : referenceDate;
    if (end.isBefore(start)) {
      return new Period(
          defaultFrom,
          referenceDate,
          "Der Zeitraum ist ungültig: „bis“ liegt vor „von“. Angezeigt wird das Jahr bis zum"
              + " Stichtag.");
    }
    return new Period(start, end, null);
  }

  private record Period(LocalDate from, LocalDate to, String error) {}
}
