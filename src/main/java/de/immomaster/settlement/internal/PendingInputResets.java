package de.immomaster.settlement.internal;

import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.core.EventPublicationRepository;
import org.springframework.modulith.events.core.TargetEventPublication;
import org.springframework.stereotype.Component;

/**
 * Tells whether an input change was committed but its reset has not run yet (spec 2.3.3). Input
 * changes reset CALCULATED periods in {@link InputDataChangeListener}, after the change committed
 * and in its own transaction. Until then a period still shows CALCULATED with results from the old
 * data, and a release would freeze them.
 *
 * <p>Reads Spring Modulith's event publication registry through its typed repository, not by SQL on
 * its table (decision 2026-12-07-settlement-pending-resets-from-event-registry). A publication to
 * the listener is stored in the transaction of the change and completed by the listener. Only
 * publications still on their way count (published, processing, resubmitted). Failed ones are
 * logged by the framework and would otherwise block every release; those last published more than
 * {@link #IN_FLIGHT} ago are left over from a restart and are not waited for either.
 */
@Component
class PendingInputResets {

  /**
   * How long a publication counts as on its way. A reset only waits for running calculations, which
   * take seconds (NF-22), so a publication older than this is no longer being delivered.
   */
  static final Duration IN_FLIGHT = Duration.ofMinutes(10);

  private static final List<EventPublication.Status> ON_THEIR_WAY =
      List.of(
          EventPublication.Status.PUBLISHED,
          EventPublication.Status.PROCESSING,
          EventPublication.Status.RESUBMITTED);

  private static final String LISTENER = InputDataChangeListener.class.getName() + ".";

  private final EventPublicationRepository publications;
  private final PartySettlementRepository partySettlements;
  private final Clock clock;

  PendingInputResets(
      EventPublicationRepository publications,
      PartySettlementRepository partySettlements,
      ObjectProvider<Clock> clock) {
    this.publications = publications;
    this.partySettlements = partySettlements;
    this.clock = clock.getIfAvailable(Clock::systemUTC);
  }

  /**
   * True if a committed input change that may affect the given period still waits for its reset:
   * the same sets {@link PeriodResetService} resets. Cost data counts for the same property and
   * year, master data for the same property. A lease change counts for the lease's property and for
   * every period that settles the lease; a ledger change names only a lease and counts for the
   * periods that settle it.
   */
  boolean anyFor(SettlementPeriod period) {
    Instant oldest = clock.instant().minus(IN_FLIGHT);
    // one query, so a publication moving between two of the statuses is not missed
    List<TargetEventPublication> pending =
        publications.findIncompletePublications().stream()
            .filter(p -> ON_THEIR_WAY.contains(p.getStatus()))
            .filter(p -> p.getTargetIdentifier().getValue().startsWith(LISTENER))
            .filter(p -> p.getLastPublicationDate().isAfter(oldest))
            .toList();
    if (pending.isEmpty()) {
      return false;
    }
    Set<Long> settledLeases =
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()).stream()
            .map(PartySettlement::getLeaseId)
            .collect(Collectors.toSet());
    return pending.stream().anyMatch(p -> mayAffect(p.getEvent(), period, settledLeases));
  }

  private static boolean mayAffect(Object event, SettlementPeriod period, Set<Long> settledLeases) {
    long propertyId = period.getPropertyId();
    return switch (event) {
      case CostDataChangedEvent e -> e.propertyId() == propertyId && e.year() == period.getYear();
      case LeaseChangedEvent e ->
          settledLeases.contains(e.leaseId())
              || (e.propertyId() != null && e.propertyId() == propertyId);
      case LedgerChangedEvent e -> settledLeases.contains(e.leaseId());
      case PropertyChangedEvent e -> e.propertyId() == propertyId;
      case RentalUnitChangedEvent e -> e.propertyId() == propertyId;
      // an event this listener doesn't know, or one that could not be read: assume it matters
      case null, default -> true;
    };
  }
}
