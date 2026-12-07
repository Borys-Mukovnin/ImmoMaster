package de.immomaster.settlement.internal;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.SettlementBooking;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Release and reopening of settlement periods (F-46, F-25, BR-08). See {@link
 * SettlementReleaseService} for the rules. The ledger booking runs in the release transaction, so a
 * failed booking leaves the period CALCULATED.
 */
@Service
@Transactional
class SettlementReleaseServiceImpl implements SettlementReleaseService {

  static final String RELEASED_ACTION = "SETTLEMENT_RELEASED";
  static final String REOPENED_ACTION = "SETTLEMENT_REOPENED";
  static final String OBJECT_TYPE = "SettlementPeriod";

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final int MAX_REASON_LENGTH = 500;

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final PeriodResetService reset;
  private final PendingInputResets pendingResets;
  private final LedgerService ledger;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  // There is no Clock bean in production; tests may provide a fixed one (same pattern as ledger).
  @Autowired
  SettlementReleaseServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      PeriodResetService reset,
      PendingInputResets pendingResets,
      LedgerService ledger,
      ApplicationEventPublisher events,
      ObjectProvider<Clock> clock) {
    this(
        periods,
        partySettlements,
        reset,
        pendingResets,
        ledger,
        events,
        clock.getIfAvailable(() -> Clock.system(BERLIN)));
  }

  SettlementReleaseServiceImpl(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      PeriodResetService reset,
      PendingInputResets pendingResets,
      LedgerService ledger,
      ApplicationEventPublisher events,
      Clock clock) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.reset = reset;
    this.pendingResets = pendingResets;
    this.ledger = ledger;
    this.events = events;
    this.clock = clock;
  }

  @Override
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public int release(long periodId, long expectedVersion) {
    SettlementPeriod period = load(periodId, expectedVersion);
    if (period.getStatus() != SettlementStatus.CALCULATED) {
      throw new BusinessException(
          "Nur eine berechnete Abrechnung kann freigegeben werden. Status: „"
              + PeriodStatusTransitions.germanName(period.getStatus())
              + "“.");
    }
    if (!period.isControlTotalsPassed()) {
      throw new BusinessException(
          "Die Kontrollsummen der Berechnung sind nicht erfüllt. Die Abrechnung kann nicht"
              + " freigegeben werden; bitte den Prüfbericht ansehen.");
    }
    // 2.3.3: a change committed just now may still have to reset this period; its results would
    // then be frozen with the old data. Checked before this transaction publishes events itself.
    if (pendingResets.anyFor(period)) {
      throw new BusinessException(
          "Gerade werden Datenänderungen verarbeitet, die diese Abrechnung betreffen können."
              + " Danach ist die Abrechnung womöglich wieder offen und muss neu berechnet werden."
              + " Bitte prüfen Sie den Status in einigen Sekunden und geben Sie dann erneut frei.");
    }
    Instant now = clock.instant();
    String user = SettlementEntity.currentUser();
    int releaseNumber = period.markReleased(now, user);
    LocalDate dueDate = LocalDate.ofInstant(now, BERLIN).plusDays(PAYMENT_TERM_DAYS);

    Set<Long> settled = new HashSet<>();
    for (PartySettlement party :
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId)) {
      settled.add(party.getLeaseId());
      ledger.bookSettlementResult(
          new SettlementBooking(
              party.getLeaseId(),
              periodId,
              releaseNumber,
              period.getPeriod(),
              party.getBalance(),
              dueDate));
    }
    if (releaseNumber > 1) {
      // sorted, so the ledger lines of a re-release come in a stable order
      for (Long leaseId : new TreeSet<>(partySettlements.findLeaseIdsEverSettled(periodId))) {
        if (!settled.contains(leaseId)) {
          ledger.reverseSettlementResult(leaseId, periodId, releaseNumber);
        }
      }
    }
    events.publishEvent(
        audit(RELEASED_ACTION, period, user, now)
            .withDetails(
                Map.of(
                    "releaseNumber", String.valueOf(releaseNumber),
                    "parties", String.valueOf(settled.size()))));
    return releaseNumber;
  }

  @Override
  @PreAuthorize("hasRole('ADMIN')")
  public void reopen(long periodId, String reason, long expectedVersion) {
    SettlementPeriod period = load(periodId, expectedVersion);
    if (!period.getStatus().isLocked()) {
      throw new BusinessException(
          "Nur eine freigegebene oder abgeschlossene Abrechnung kann wiedereröffnet werden."
              + " Status: „"
              + PeriodStatusTransitions.germanName(period.getStatus())
              + "“.");
    }
    String cleanReason = reason == null ? "" : reason.strip();
    if (cleanReason.isEmpty()) {
      throw new BusinessException("Bitte eine Begründung für die Wiedereröffnung angeben.");
    }
    if (cleanReason.length() > MAX_REASON_LENGTH) {
      throw new BusinessException(
          "Die Begründung darf höchstens " + MAX_REASON_LENGTH + " Zeichen lang sein.");
    }
    SettlementStatus from = period.getStatus();
    reset.resetToOpen(period);
    events.publishEvent(
        audit(REOPENED_ACTION, period, SettlementEntity.currentUser(), clock.instant())
            .withDetails(
                Map.of(
                    "reason", cleanReason,
                    "fromStatus", from.name(),
                    "releaseNumber", String.valueOf(period.getReleaseNumber()))));
  }

  private SettlementPeriod load(long periodId, long expectedVersion) {
    SettlementPeriod period =
        periods
            .findById(periodId)
            .orElseThrow(
                () -> new BusinessException("Die Abrechnungsperiode wurde nicht gefunden."));
    if (period.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "settlement period " + periodId + " was changed meanwhile");
    }
    return period;
  }

  private static AuditEvent audit(String action, SettlementPeriod period, String user, Instant at) {
    return new AuditEvent(
        action,
        OBJECT_TYPE,
        String.valueOf(period.getId()),
        user,
        at,
        Map.of(
            "propertyId", String.valueOf(period.getPropertyId()),
            "year", String.valueOf(period.getYear())));
  }
}
