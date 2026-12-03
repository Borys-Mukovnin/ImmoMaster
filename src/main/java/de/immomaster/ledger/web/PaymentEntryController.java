package de.immomaster.ledger.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.internal.PaymentInput;
import de.immomaster.ledger.internal.PaymentService;
import de.immomaster.ledger.web.PaymentProposals.Facts;
import de.immomaster.ledger.web.PaymentProposals.Proposal;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Records a payment (F-21, F-22, UC-07): enter it, confirm the lease, see the allocation, save.
 * Only ADMIN and CLERK (spec 3.3.1). Everything is sent by POST, so no IBAN ends up in a URL.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
class PaymentEntryController {

  private static final String VIEW = "ledger/payment-new";
  private static final String URL = "/ledger/payments/new";

  private final PaymentService payments;
  private final PaymentProposals proposals;
  private final PaymentResults results;
  private final Validator validator;
  private final Clock clock;

  PaymentEntryController(
      PaymentService payments,
      PaymentProposals proposals,
      PaymentResults results,
      Validator validator,
      ObjectProvider<Clock> clock) {
    this.payments = payments;
    this.proposals = proposals;
    this.results = results;
    this.validator = validator;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  /** Empty form (step 1); {@code leaseId} preselects the lease, e.g. from its account page. */
  @GetMapping(URL)
  String form(@RequestParam(required = false) String leaseId, Model model) {
    PaymentForm form = new PaymentForm();
    form.setPaymentDate(LocalDate.now(clock).toString());
    form.setChoice(leaseId);
    model.addAttribute("form", form);
    return render(model, null);
  }

  /** Suggests leases and shows the allocation (steps 2–4); nothing is saved. */
  @PostMapping(URL)
  String preview(@ModelAttribute("form") PaymentForm form, BindingResult binding, Model model) {
    PaymentInput input = form.toInput(validator, binding);
    return render(model, binding.hasErrors() ? null : propose(form, input));
  }

  /** Saves the payment as previewed (step 5). If the preview changed, it is shown again first. */
  @PostMapping(value = URL, params = "save")
  String save(
      @ModelAttribute("form") PaymentForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    PaymentInput input = form.toInput(validator, binding);
    if (binding.hasErrors()) {
      return render(model, null);
    }
    Proposal proposal = propose(form, input);
    if (!proposal.confirmedBy(form)) {
      model.addAttribute("error", PaymentResults.notConfirmed(proposal));
      return render(model, proposal);
    }
    try {
      payments.record(
          new PaymentInput(
              input.paymentDate(),
              input.amount(),
              input.payerIban(),
              input.remittanceInfo(),
              proposal.leaseId(),
              input.designation()));
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, proposal);
    }
    redirect.addFlashAttribute(
        "success",
        results.saved(
            Money.of(input.amount()), input.paymentDate(), proposal, LocalDate.now(clock)));
    return "redirect:" + URL;
  }

  private Proposal propose(PaymentForm form, PaymentInput input) {
    Facts facts =
        new Facts(
            null,
            input.paymentDate(),
            Money.of(input.amount()),
            input.payerIban(),
            input.remittanceInfo(),
            input.designation());
    return proposals.propose(facts, form, true);
  }

  private static String render(Model model, Proposal proposal) {
    model.addAttribute("proposal", proposal);
    model.addAttribute("types", PaymentResults.types());
    return VIEW;
  }
}
