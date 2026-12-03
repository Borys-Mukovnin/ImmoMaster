package de.immomaster.lease.internal;

import static de.immomaster.lease.internal.LeaseWriteServiceImpl.checkAmount;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.DepositAboveLimitException;
import de.immomaster.lease.DepositData;
import de.immomaster.lease.DepositDetails;
import de.immomaster.lease.DepositPaymentData;
import de.immomaster.lease.DepositService;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.RentComponentType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link DepositService} on the lease aggregate. See the interface for the rules. */
@Service
class DepositServiceImpl implements DepositService {

  /** E-22: how many net base rents a residential deposit may be without a reason. */
  static final String LIMIT_PARAMETER = "lease.deposit-max-net-base-rents";

  private static final int MAX_OFFSET_NOTE = 1000;
  private static final int MAX_EXCESS_REASON = 500;

  private final LeaseRepository leases;
  private final LeaseService leaseQueries;
  private final SystemParameters parameters;
  private final EntityManager em;

  DepositServiceImpl(
      LeaseRepository leases,
      LeaseService leaseQueries,
      SystemParameters parameters,
      EntityManager em) {
    this.leases = leases;
    this.leaseQueries = leaseQueries;
    this.parameters = parameters;
    this.em = em;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<DepositDetails> deposit(long leaseId) {
    return leases
        .findById(leaseId)
        .flatMap(DepositServiceImpl::depositOf)
        .map(DepositServiceImpl::details);
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Money> depositLimit(long leaseId) {
    return leases.findById(leaseId).flatMap(this::limitOf);
  }

  @Override
  @Transactional(readOnly = true)
  public boolean depositEditable(long leaseId) {
    return leases
        .findById(leaseId)
        .filter(l -> !l.isDraft() && l.getAnonymizedOn() == null)
        .isPresent();
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public LeaseSaveResult saveDeposit(long leaseId, long expectedVersion, DepositData data) {
    Lease lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new BusinessException("Der Mietvertrag existiert nicht."));
    if (lease.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Lease.class, leaseId);
    }
    if (lease.isDraft()) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist ein Entwurf. Die Kaution wird nach dem Anlegen erfasst.");
    }
    if (lease.getAnonymizedOn() != null) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist anonymisiert und kann nicht geändert werden.");
    }
    List<String> warnings = new ArrayList<>(check(lease, data));
    String reason = text(data.excessReason());
    Optional<Money> limit = limitOf(lease);
    if (limit.isPresent() && data.amount().isGreaterThan(limit.get())) {
      String text =
          "Die Kaution von "
              + data.amount().format()
              + " übersteigt "
              + factor()
              + " Nettokaltmieten ("
              + limit.get().format()
              + ", § 551 Abs. 1 BGB).";
      if (reason == null) {
        throw new DepositAboveLimitException(
            text + " Speichern ist nur mit Begründung möglich.", limit.get());
      }
      warnings.add("Hinweis: " + text + " Gespeichert mit Begründung.");
    } else {
      reason = null;
    }
    // F-85: the deposit belongs to the lease aggregate; raise its version (see Lease). Only after
    // the checks, so a rejected save writes nothing.
    em.lock(lease, LockModeType.PESSIMISTIC_FORCE_INCREMENT);

    Deposit deposit =
        depositOf(lease)
            .orElseGet(() -> lease.addDeposit(new Deposit(data.depositType(), data.amount())));
    deposit.change(data.depositType(), data.amount(), reason);
    deposit.replacePayments(
        data.payments().stream()
            .sorted(Comparator.comparing(DepositPaymentData::receivedOn))
            .map(p -> new DepositPayment(p.receivedOn(), p.amount()))
            .toList());
    deposit.recordRefund(data.refundDate(), data.refundAmount(), text(data.offsetNote()));
    em.flush();

    LeaseSummary summary = leaseQueries.findById(leaseId).orElseThrow();
    return new LeaseSaveResult(summary, lease.getVersion(), warnings);
  }

  /** Checks the input and returns the warnings that don't block saving. */
  private static List<String> check(Lease lease, DepositData data) {
    if (data == null || data.depositType() == null) {
      throw new BusinessException("Bitte die Kautionsart wählen.");
    }
    if (data.amount() == null) {
      throw new BusinessException("Bitte den Kautionsbetrag angeben.");
    }
    checkAmount(data.amount(), "Der Kautionsbetrag");
    if (!data.amount().isPositive()) {
      throw new BusinessException("Der Kautionsbetrag muss größer als 0 € sein.");
    }
    for (DepositPaymentData payment : data.payments()) {
      if (payment == null || payment.receivedOn() == null || payment.amount() == null) {
        throw new BusinessException("Bitte bei jedem Eingang Datum und Betrag angeben.");
      }
      checkAmount(payment.amount(), "Ein Eingang");
      if (!payment.amount().isPositive()) {
        throw new BusinessException("Ein Eingang muss größer als 0 € sein.");
      }
    }
    if ((data.refundDate() == null) != (data.refundAmount() == null)) {
      throw new BusinessException("Für die Rückzahlung bitte Datum und Betrag angeben.");
    }
    checkAmount(data.refundAmount(), "Der Rückzahlungsbetrag");
    if (data.refundDate() != null && data.refundDate().isBefore(lease.getStartDate())) {
      throw new BusinessException("Die Rückzahlung kann nicht vor dem Mietbeginn liegen.");
    }
    String note = text(data.offsetNote());
    if (note != null && note.length() > MAX_OFFSET_NOTE) {
      throw new BusinessException(
          "Der Verrechnungsvermerk darf höchstens " + MAX_OFFSET_NOTE + " Zeichen lang sein.");
    }
    String reason = text(data.excessReason());
    if (reason != null && reason.length() > MAX_EXCESS_REASON) {
      throw new BusinessException(
          "Die Begründung darf höchstens " + MAX_EXCESS_REASON + " Zeichen lang sein.");
    }

    List<String> warnings = new ArrayList<>();
    Money received = Money.sum(data.payments().stream().map(DepositPaymentData::amount).toList());
    if (received.isGreaterThan(data.amount())) {
      warnings.add(
          "Hinweis: Die Eingänge ("
              + received.format()
              + ") übersteigen den Kautionsbetrag ("
              + data.amount().format()
              + ").");
    }
    if (data.refundAmount() != null && data.refundAmount().isGreaterThan(received)) {
      warnings.add(
          "Hinweis: Die Rückzahlung ("
              + data.refundAmount().format()
              + ") ist höher als die eingegangene Kaution ("
              + received.format()
              + ").");
    }
    return warnings;
  }

  private Optional<Money> limitOf(Lease lease) {
    if (lease.getLeaseType() != LeaseType.RESIDENTIAL) {
      return Optional.empty();
    }
    return lease.getConditionPeriods().stream()
        .min(Comparator.comparing(ConditionPeriod::getValidFrom))
        .flatMap(first ->
            first.getRentComponents().stream()
                .filter(c -> c.getComponentType() == RentComponentType.BASE_RENT)
                .map(RentComponent::getMonthlyAmount)
                .findFirst())
        .map(baseRent -> baseRent.times(factor()));
  }

  private int factor() {
    return parameters.getInt(LIMIT_PARAMETER);
  }

  /** One deposit per lease: this service only ever adds the first one (no DB constraint). */
  private static Optional<Deposit> depositOf(Lease lease) {
    return lease.getDeposits().stream().findFirst();
  }

  private static DepositDetails details(Deposit deposit) {
    List<DepositPaymentData> payments =
        deposit.getPayments().stream()
            .map(p -> new DepositPaymentData(p.getReceivedOn(), p.getAmount()))
            .toList();
    return new DepositDetails(
        deposit.getDepositType(),
        deposit.getAmount(),
        payments,
        Money.sum(payments.stream().map(DepositPaymentData::amount).toList()),
        deposit.getRefundDate(),
        deposit.getRefundAmount(),
        deposit.getOffsetNote(),
        deposit.getExcessReason());
  }

  /** Trimmed text, {@code null} if empty. */
  private static String text(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
