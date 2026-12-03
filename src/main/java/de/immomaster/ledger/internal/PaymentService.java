package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.Iban;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.PaymentRecordedEvent;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/**
 * Records incoming payments and suggests their lease (F-21, UC-07 steps 1–2, 2a). Every change
 * allocates the lease's payments right away ({@link AllocationService}, F-22). ADMIN and CLERK
 * record and assign; MANAGEMENT reads with masked IBANs (spec 3.3.1).
 */
@Service
@Validated
@Transactional(readOnly = true)
public class PaymentService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String READ_ROLES = "hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')";

  /** Upper bound of lease-number lookups per remittance text (it has at most 500 characters). */
  private static final int MAX_NUMBER_CANDIDATES = 20;

  private final PaymentRepository payments;
  private final LeaseService leases;
  private final PersonService persons;
  private final ApplicationEventPublisher events;
  private final AllocationService allocation;

  PaymentService(
      PaymentRepository payments,
      LeaseService leases,
      PersonService persons,
      ApplicationEventPublisher events,
      AllocationService allocation) {
    this.payments = payments;
    this.leases = leases;
    this.persons = persons;
    this.events = events;
    this.allocation = allocation;
  }

  /**
   * Records a payment (UC-07 step 1). With a lease it is assigned, without one it stays open for
   * the clarification list (2a). Publishes {@link PaymentRecordedEvent}.
   *
   * @param input the validated input (BR-11, BR-06)
   * @return the payment ID
   * @throws BusinessException if the lease does not exist or is a draft
   */
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long record(@Valid PaymentInput input) {
    if (input.leaseId() != null) {
      requireAssignableLease(input.leaseId());
    }
    Payment payment =
        payments.save(
            new Payment(
                input.paymentDate(),
                Money.of(input.amount()),
                input.payerIban(),
                input.remittanceInfo(),
                input.leaseId(),
                input.designation()));
    if (payment.getLeaseId() != null) {
      allocation.reallocate(payment.getLeaseId()); // UC-07 step 3, E-03
    }
    events.publishEvent(new PaymentRecordedEvent(payment.getId(), payment.getLeaseId()));
    return payment.getId();
  }

  /**
   * Sets or removes the payment designation of a payment (UC-07 step 4, § 366 Abs. 1 BGB) and
   * recomputes the allocation of its lease.
   *
   * @param designation e.g. {@code BASE_RENT} for "base rent only"; null = allocation per E-03
   * @param version the version the clerk saw (F-85)
   * @throws BusinessException if the payment doesn't exist
   * @throws OptimisticLockingFailureException if the payment changed meanwhile
   */
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void changeDesignation(long paymentId, ChargeType designation, long version) {
    Payment payment =
        payments
            .findById(paymentId)
            .orElseThrow(() -> new BusinessException("Die Zahlung wurde nicht gefunden."));
    if (payment.getVersion() != version) {
      throw new OptimisticLockingFailureException("payment " + paymentId + " changed meanwhile");
    }
    payment.designate(designation);
    if (payment.getLeaseId() != null) {
      payments.flush();
      allocation.reallocate(payment.getLeaseId());
    }
    events.publishEvent(new PaymentRecordedEvent(paymentId, payment.getLeaseId()));
  }

  /**
   * Assigns an open payment to a lease after clarification (UC-07 2a). Allocates the payment right
   * away and publishes {@link PaymentRecordedEvent}.
   *
   * @param version the version the clerk saw (F-85)
   * @throws BusinessException if the payment or lease doesn't exist, or the payment is assigned
   * @throws OptimisticLockingFailureException if the payment changed meanwhile
   */
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void assign(long paymentId, long leaseId, long version) {
    Payment payment =
        payments
            .findById(paymentId)
            .orElseThrow(() -> new BusinessException("Die Zahlung wurde nicht gefunden."));
    if (payment.getVersion() != version) {
      throw new OptimisticLockingFailureException("payment " + paymentId + " changed meanwhile");
    }
    if (!payment.isOpen()) {
      throw new BusinessException("Die Zahlung ist bereits einem Vertrag zugeordnet.");
    }
    requireAssignableLease(leaseId);
    payment.assignTo(leaseId);
    payments.flush();
    allocation.reallocate(leaseId);
    events.publishEvent(new PaymentRecordedEvent(paymentId, leaseId));
  }

  /**
   * Suggests the lease of a payment (F-21, UC-07 step 2):
   *
   * <ol>
   *   <li>a lease number in the remittance information → that lease (case and surrounding
   *       punctuation ignored);
   *   <li>otherwise the leases of persons with the payer IBAN: those running on the payment date
   *       with the person as party then; if there are none, the person's other leases, newest first
   *       (a former tenant paying arrears, or a payment just before the start). Several =
   *       ambiguous, the clerk chooses;
   *   <li>none → empty, the payment stays open.
   * </ol>
   *
   * <p>Only for roles that record payments: it reveals which lease an IBAN belongs to (3.3.1).
   *
   * @return the suggestions; empty if nothing matches
   */
  @PreAuthorize(WRITE_ROLES)
  public List<LeaseSuggestion> suggestLeases(
      String payerIban, String remittanceInfo, LocalDate paymentDate) {
    Objects.requireNonNull(paymentDate, "paymentDate");
    List<LeaseSuggestion> byNumber = byLeaseNumber(remittanceInfo);
    if (!byNumber.isEmpty()) {
      return byNumber;
    }
    return byIban(payerIban, paymentDate);
  }

  /**
   * Payments without a lease, for the clarification list (UC-07 2a).
   *
   * @return oldest first
   */
  @PreAuthorize(READ_ROLES)
  public List<PaymentView> openPayments() {
    boolean clearIban = mayReadClearIban();
    return payments.findOpen().stream().map(p -> view(p, clearIban)).toList();
  }

  /**
   * One payment for display.
   *
   * @return the payment, empty if it doesn't exist
   */
  @PreAuthorize(READ_ROLES)
  public Optional<PaymentView> findById(long paymentId) {
    boolean clearIban = mayReadClearIban();
    return payments.findById(paymentId).map(p -> view(p, clearIban));
  }

  private List<LeaseSuggestion> byLeaseNumber(String remittanceInfo) {
    if (remittanceInfo == null || remittanceInfo.isBlank()) {
      return List.of();
    }
    Map<Long, LeaseSuggestion> found = new LinkedHashMap<>();
    candidates(remittanceInfo).stream()
        .map(leases::findByLeaseNumber)
        .flatMap(Optional::stream)
        .filter(lease -> !lease.draft())
        .forEach(lease ->
            found.putIfAbsent(
                lease.id(),
                new LeaseSuggestion(
                    lease.id(),
                    lease.leaseNumber(),
                    lease.propertyId(),
                    LeaseSuggestion.Reason.LEASE_NUMBER)));
    return List.copyOf(found.values());
  }

  /**
   * Words of the remittance text that could be a lease number: they contain a digit. Lease numbers
   * contain hyphens (e.g. "V-2025-014"), so only spaces and other punctuation separate words.
   */
  static List<String> candidates(String remittanceInfo) {
    List<String> result = new ArrayList<>();
    for (String word : remittanceInfo.split("[\\s,;:/()\\[\\]#]+")) {
      String trimmed = word.replaceAll("^[.\\-]+|[.\\-]+$", "");
      if (trimmed.length() >= 3
          && trimmed.chars().anyMatch(Character::isDigit)
          && !result.contains(trimmed)) {
        result.add(trimmed);
        if (result.size() == MAX_NUMBER_CANDIDATES) {
          break;
        }
      }
    }
    return result;
  }

  private List<LeaseSuggestion> byIban(String payerIban, LocalDate date) {
    if (!Iban.isValid(payerIban)) {
      return List.of();
    }
    Map<Long, LeaseSuggestion> current = new LinkedHashMap<>();
    Map<Long, LeaseSuggestion> other = new LinkedHashMap<>();
    for (PersonSummary person : persons.findByIban(payerIban)) {
      for (LeaseSummary lease : leases.leasesOfPerson(person.id())) {
        if (lease.draft() || current.containsKey(lease.id())) {
          continue;
        }
        LeaseSuggestion suggestion =
            new LeaseSuggestion(
                lease.id(), lease.leaseNumber(), lease.propertyId(), LeaseSuggestion.Reason.IBAN);
        boolean partyOnDate =
            lease.term().contains(date)
                && leases.partiesOf(lease.id()).stream()
                    .anyMatch((LeasePartySummary p) ->
                        p.personId() == person.id() && p.validity().contains(date));
        if (partyOnDate) {
          current.put(lease.id(), suggestion);
          other.remove(lease.id());
        } else {
          other.putIfAbsent(lease.id(), suggestion);
        }
      }
    }
    return List.copyOf(current.isEmpty() ? other.values() : current.values());
  }

  private void requireAssignableLease(long leaseId) {
    LeaseSummary lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new BusinessException("Der Vertrag wurde nicht gefunden."));
    if (lease.draft()) {
      throw new BusinessException(
          "Vertrag " + lease.leaseNumber() + " ist ein Entwurf und kann keine Zahlungen erhalten.");
    }
  }

  private static PaymentView view(Payment p, boolean clearIban) {
    String iban = clearIban ? Iban.format(p.getPayerIban()) : Iban.mask(p.getPayerIban());
    return new PaymentView(
        p.getId(),
        p.getPaymentDate(),
        p.getAmount(),
        iban,
        p.getRemittanceInfo(),
        p.getLeaseId(),
        p.getSource(),
        p.getDesignation(),
        p.getVersion());
  }

  /** ADMIN and CLERK see the IBAN in clear text; everyone else masked (spec 3.3.1). */
  private static boolean mayReadClearIban() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null) {
      return false;
    }
    return authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .anyMatch(a -> a.equals("ROLE_ADMIN") || a.equals("ROLE_CLERK"));
  }
}
