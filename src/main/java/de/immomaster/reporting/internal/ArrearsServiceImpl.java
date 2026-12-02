package de.immomaster.reporting.internal;

import de.immomaster.common.Money;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.LedgerService;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.ArrearsService;
import de.immomaster.reporting.internal.ArrearsLevels.Evaluation;
import de.immomaster.reporting.internal.query.ArrearsQueries;
import de.immomaster.reporting.internal.query.ArrearsQueries.LeaseLabel;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-61: arrears per lease from the ledger, with the levels of E-23. The amounts come only from
 * {@link LedgerService}, because the allocation of payments (E-03) lives there.
 */
@Service
class ArrearsServiceImpl implements ArrearsService {

  static final String NOTICE_DAYS = "reporting.arrears-notice-days";
  static final String WARNING_MONTHLY_RENTS = "reporting.arrears-warning-monthly-rents";

  private static final Comparator<EvaluatedArrears> ORDER =
      Comparator.comparing((EvaluatedArrears a) -> a.entry().level(), Comparator.reverseOrder())
          .thenComparing(a -> a.entry().amount(), Comparator.reverseOrder())
          .thenComparing(a -> a.entry().leaseNumber());

  private final LedgerService ledger;
  private final LeaseService leases;
  private final ArrearsQueries queries;
  private final SystemParameters parameters;

  ArrearsServiceImpl(
      LedgerService ledger,
      LeaseService leases,
      ArrearsQueries queries,
      SystemParameters parameters) {
    this.ledger = ledger;
    this.leases = leases;
    this.queries = queries;
    this.parameters = parameters;
  }

  @Override
  @Transactional(readOnly = true)
  public List<ArrearsEntry> arrears(Long propertyId, LocalDate referenceDate) {
    return evaluate(propertyId, referenceDate).stream().map(EvaluatedArrears::entry).toList();
  }

  /**
   * Like {@link #arrears(Long, LocalDate)}, with what led to each level, for the alert texts.
   *
   * <p>Deliberately not {@code @Transactional}: it runs in the caller's transaction (the alert
   * service's or {@link #arrears}'s). An interceptor here would mark the alert service's
   * transaction rollback-only on {@link LedgerNotReadyException}, and the dashboard would fail on
   * commit although the alert source handles the exception.
   *
   * @return in the order of {@link #arrears(Long, LocalDate)}
   * @throws LedgerNotReadyException while the ledger's arrears API is still a stub (#15)
   */
  List<EvaluatedArrears> evaluate(Long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    // Read on every call, so a threshold the administrator changes applies at once (F-84).
    ArrearsLevels levels =
        new ArrearsLevels(
            parameters.getInt(NOTICE_DAYS), parameters.getDecimal(WARNING_MONTHLY_RENTS));
    List<PropertyArrears> found = new ArrayList<>();
    for (long property : queries.propertyIds(propertyId)) {
      for (Arrears arrears : arrearsOfProperty(property, referenceDate)) {
        found.add(new PropertyArrears(property, arrears));
      }
    }
    Map<Long, LeaseLabel> labels =
        queries.leaseLabels(
            found.stream().map(f -> f.arrears().leaseId()).distinct().toList(), referenceDate);
    List<EvaluatedArrears> result = new ArrayList<>();
    for (PropertyArrears f : found) {
      LeaseLabel label = labels.get(f.arrears().leaseId());
      if (label == null) {
        throw new IllegalStateException("Lease not found: " + f.arrears().leaseId());
      }
      Money monthlyRent = monthlyRent(label, referenceDate);
      Optional<Evaluation> evaluation = levels.evaluate(f.arrears(), monthlyRent);
      evaluation.ifPresent(e ->
          result.add(
              new EvaluatedArrears(
                  new ArrearsEntry(
                      label.leaseId(),
                      label.leaseNumber(),
                      f.propertyId(),
                      label.partyName(),
                      label.unitCodes(),
                      e.amount(),
                      e.oldestOpenDueDate(),
                      e.level()),
                  e)));
    }
    result.sort(ORDER);
    return result;
  }

  /**
   * R-14: the current gross rent, i.e. all rent components valid on the reference date, or on the
   * last day of the lease if it ended before.
   */
  private Money monthlyRent(LeaseLabel lease, LocalDate referenceDate) {
    LocalDate day =
        lease.endDate() != null && lease.endDate().isBefore(referenceDate)
            ? lease.endDate()
            : referenceDate;
    return Money.sum(
        leases.rentComponentsFor(lease.leaseId(), YearMonth.from(day)).stream()
            .filter(component -> component.validWithinMonth().contains(day))
            .map(MonthlyRentComponent::monthlyAmount)
            .toList());
  }

  // TODO #15: remove the catch and LedgerNotReadyException once the ledger stub is replaced.
  private List<Arrears> arrearsOfProperty(long propertyId, LocalDate referenceDate) {
    try {
      return ledger.arrearsOfProperty(propertyId, referenceDate);
    } catch (UnsupportedOperationException e) {
      throw new LedgerNotReadyException(e);
    }
  }

  /** The ledger does not provide arrears yet (stub until #15). */
  static final class LedgerNotReadyException extends RuntimeException {
    LedgerNotReadyException(UnsupportedOperationException cause) {
      super(cause.getMessage(), cause);
    }
  }

  private record PropertyArrears(long propertyId, Arrears arrears) {}

  /** An arrears list entry and the evaluation behind it. */
  record EvaluatedArrears(ArrearsEntry entry, Evaluation evaluation) {}
}
