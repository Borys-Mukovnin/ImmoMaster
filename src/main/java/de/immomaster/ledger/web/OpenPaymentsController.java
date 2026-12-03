package de.immomaster.ledger.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.ledger.internal.PaymentService;
import de.immomaster.ledger.internal.PaymentView;
import de.immomaster.ledger.web.PaymentProposals.Facts;
import de.immomaster.ledger.web.PaymentProposals.Proposal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Clarification list of payments without a lease (F-21, UC-07 2a) and their assignment. MANAGEMENT
 * only reads the list, with masked IBANs (spec 3.3.1).
 */
@Controller
class OpenPaymentsController {

  private static final String LIST_VIEW = "ledger/payment-open";
  private static final String ASSIGN_VIEW = "ledger/payment-assign";
  private static final String LIST_URL = "/ledger/payments/open";
  private static final String ASSIGN_URL = "/ledger/payments/{id:\\d{1,18}}/assign";
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final PaymentService payments;
  private final PaymentProposals proposals;
  private final PaymentResults results;
  private final Clock clock;

  OpenPaymentsController(
      PaymentService payments,
      PaymentProposals proposals,
      PaymentResults results,
      ObjectProvider<Clock> clock) {
    this.payments = payments;
    this.proposals = proposals;
    this.results = results;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  /** The clarification list, oldest payment first. */
  @GetMapping(LIST_URL)
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  String list(Model model) {
    model.addAttribute("payments", payments.openPayments());
    model.addAttribute("types", PaymentResults.types());
    return LIST_VIEW;
  }

  /** Suggestions, search and allocation preview for an open payment; nothing is saved. */
  @GetMapping(ASSIGN_URL)
  @PreAuthorize(WRITE_ROLES)
  String assignForm(@PathVariable long id, Model model, RedirectAttributes redirect) {
    return preview(id, new PaymentChoiceForm(), model, redirect);
  }

  /** Same page after choosing or searching a lease. */
  @PostMapping(ASSIGN_URL)
  @PreAuthorize(WRITE_ROLES)
  String preview(
      @PathVariable long id,
      @ModelAttribute("form") PaymentChoiceForm form,
      Model model,
      RedirectAttributes redirect) {
    Optional<PaymentView> payment = openPayment(id);
    if (payment.isEmpty()) {
      return notOpen(redirect);
    }
    return render(model, form, payment.get(), propose(form, payment.get()));
  }

  /** Assigns the payment to the lease as previewed. */
  @PostMapping(value = ASSIGN_URL, params = "save")
  @PreAuthorize(WRITE_ROLES)
  String assign(
      @PathVariable long id,
      @RequestParam long version,
      @ModelAttribute("form") PaymentChoiceForm form,
      Model model,
      RedirectAttributes redirect) {
    Optional<PaymentView> found = openPayment(id);
    if (found.isEmpty()) {
      return notOpen(redirect);
    }
    PaymentView payment = found.get();
    Proposal proposal = propose(form, payment);
    if (!proposal.confirmedBy(form)) {
      model.addAttribute("error", PaymentResults.notConfirmed(proposal));
      return render(model, form, payment, proposal);
    }
    try {
      payments.assign(id, proposal.leaseId(), version);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, form, payment, proposal);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return "redirect:" + LIST_URL;
    }
    redirect.addFlashAttribute(
        "success",
        results.saved(payment.amount(), payment.paymentDate(), proposal, LocalDate.now(clock)));
    return "redirect:" + LIST_URL;
  }

  private Optional<PaymentView> openPayment(long id) {
    return payments.findById(id).filter(p -> p.leaseId() == null);
  }

  private static String notOpen(RedirectAttributes redirect) {
    redirect.addFlashAttribute(
        "error", "Die Zahlung wurde nicht gefunden oder ist bereits einem Vertrag zugeordnet.");
    return "redirect:" + LIST_URL;
  }

  private Proposal propose(PaymentChoiceForm form, PaymentView payment) {
    Facts facts =
        new Facts(
            payment.id(),
            payment.paymentDate(),
            payment.amount(),
            payment.payerIban(),
            payment.remittanceInfo(),
            payment.designation());
    return proposals.propose(facts, form, false);
  }

  private static String render(
      Model model, PaymentChoiceForm form, PaymentView payment, Proposal proposal) {
    model.addAttribute("form", form);
    model.addAttribute("payment", payment);
    model.addAttribute("proposal", proposal);
    model.addAttribute("types", PaymentResults.types());
    return ASSIGN_VIEW;
  }
}
