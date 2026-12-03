package de.immomaster.ledger.web;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.internal.AllocationPreview;
import de.immomaster.ledger.internal.AllocationService;
import de.immomaster.ledger.internal.LeaseOption;
import de.immomaster.ledger.internal.LeaseOptions;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Steps 2 and 3 of UC-07, shared by recording and assigning a payment: which leases to choose from,
 * which one is chosen, and how the payment would be allocated to it.
 */
@Component
class PaymentProposals {

  /** Choice "leave the payment open" (UC-07 2a). */
  static final String OPEN = "open";

  private final LeaseOptions options;
  private final AllocationService allocation;

  PaymentProposals(LeaseOptions options, AllocationService allocation) {
    this.options = options;
    this.allocation = allocation;
  }

  /**
   * The payment the proposal is for, already validated.
   *
   * @param openPaymentId the open payment to assign, {@code null} for a new payment
   */
  record Facts(
      Long openPaymentId,
      LocalDate date,
      Money amount,
      String iban,
      String remittance,
      ChargeType designation) {}

  /**
   * What the page shows.
   *
   * @param choice lease ID, {@link #OPEN}, or {@code null} while the clerk has to choose
   * @param suggested the suggested lease IDs, sent back to notice that the suggestions changed
   * @param preview the allocation to the chosen lease, {@code null} without a lease
   * @param fingerprint identifies exactly this choice and allocation, {@code null} without a choice
   * @param nothingFound whether the search found no lease
   */
  record Proposal(
      List<LeaseOption> options,
      String choice,
      String suggested,
      AllocationPreview preview,
      String fingerprint,
      boolean nothingFound) {

    /** The chosen lease, {@code null} if the payment stays open or nothing is chosen. */
    Long leaseId() {
      return parseLeaseId(choice);
    }

    /** Whether the clerk has seen exactly this choice and allocation, so it may be saved. */
    boolean confirmedBy(PaymentChoiceForm form) {
      return fingerprint != null && fingerprint.equals(form.getFingerprint());
    }
  }

  /**
   * Builds the proposal. A single suggestion is preselected; several are ambiguous, so the clerk
   * chooses. If the suggestions changed since the last time (e.g. a corrected IBAN), the earlier
   * choice no longer counts.
   *
   * @param mayStayOpen whether "leave open" is a choice; it is the default without suggestions
   */
  Proposal propose(Facts facts, PaymentChoiceForm form, boolean mayStayOpen) {
    List<LeaseOption> shown =
        new ArrayList<>(options.suggested(facts.iban(), facts.remittance(), facts.date()));
    String suggested =
        shown.stream().map(o -> Long.toString(o.leaseId())).collect(Collectors.joining(","));
    List<LeaseOption> found = options.search(form.getLeaseQuery(), facts.date());

    String choice = validChoice(form, suggested, facts.date(), mayStayOpen);
    if (choice == null && shown.size() == 1) {
      choice = suggested;
    } else if (choice == null && shown.isEmpty() && mayStayOpen) {
      choice = OPEN;
    }

    found.forEach(o -> addIfMissing(shown, o));
    Long leaseId = parseLeaseId(choice);
    AllocationPreview preview = null;
    if (leaseId != null) {
      options.find(leaseId, facts.date()).ifPresent(o -> addIfMissing(shown, o));
      preview = preview(leaseId, facts);
    }
    boolean searched = form.getLeaseQuery() != null && !form.getLeaseQuery().isBlank();
    return new Proposal(
        List.copyOf(shown),
        choice,
        suggested,
        preview,
        choice == null ? null : fingerprint(choice, form.getLeaseQuery(), facts, preview),
        searched && found.isEmpty());
  }

  /** The submitted choice if it still counts and can be chosen, otherwise {@code null}. */
  private String validChoice(
      PaymentChoiceForm form, String suggested, LocalDate date, boolean mayStayOpen) {
    if (form.getSuggested() != null && !form.getSuggested().equals(suggested)) {
      return null;
    }
    if (OPEN.equals(form.getChoice())) {
      return mayStayOpen ? OPEN : null;
    }
    Long leaseId = parseLeaseId(form.getChoice());
    return leaseId != null && options.find(leaseId, date).isPresent() ? leaseId.toString() : null;
  }

  private AllocationPreview preview(long leaseId, Facts facts) {
    return facts.openPaymentId() == null
        ? allocation.preview(leaseId, facts.date(), facts.amount(), facts.designation())
        : allocation.previewAssignment(
            facts.openPaymentId(), leaseId, facts.date(), facts.amount(), facts.designation());
  }

  /** The search text is part of it: a search that was typed but not run must not be ignored. */
  private static String fingerprint(
      String choice, String leaseQuery, Facts facts, AllocationPreview preview) {
    String seen =
        String.join(
            "|",
            choice,
            leaseQuery == null ? "" : leaseQuery.strip(),
            facts.date().toString(),
            facts.amount().format(),
            String.valueOf(facts.designation()),
            String.valueOf(preview));
    return UUID.nameUUIDFromBytes(seen.getBytes(StandardCharsets.UTF_8)).toString();
  }

  private static void addIfMissing(List<LeaseOption> shown, LeaseOption option) {
    if (shown.stream().noneMatch(o -> o.leaseId() == option.leaseId())) {
      shown.add(option);
    }
  }

  private static Long parseLeaseId(String choice) {
    if (choice == null) {
      return null;
    }
    try {
      return Long.valueOf(choice);
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
