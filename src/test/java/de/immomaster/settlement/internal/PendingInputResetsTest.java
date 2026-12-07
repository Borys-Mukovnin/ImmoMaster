package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.modulith.events.EventPublication.Status;
import org.springframework.modulith.events.core.EventPublicationRepository;
import org.springframework.modulith.events.core.PublicationTargetIdentifier;
import org.springframework.modulith.events.core.TargetEventPublication;
import org.springframework.test.util.ReflectionTestUtils;

/** Which pending input changes keep a release of a period waiting (2.3.3, F-46, decision #264). */
class PendingInputResetsTest {

  private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");
  private static final String LISTENER =
      InputDataChangeListener.class.getName() + ".on(de.immomaster.costs.CostDataChangedEvent)";
  private static final long PERIOD_ID = 70L;
  private static final long SETTLED_LEASE = 5L;

  private final EventPublicationRepository repository = mock(EventPublicationRepository.class);
  private final PartySettlementRepository partySettlements = mock(PartySettlementRepository.class);
  private final SettlementPeriod period = new SettlementPeriod(7L, 2025, DateRange.ofYear(2025));
  private PendingInputResets pending;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    ObjectProvider<Clock> clock = mock(ObjectProvider.class);
    when(clock.getIfAvailable(any())).thenReturn(Clock.fixed(NOW, ZoneOffset.UTC));
    pending = new PendingInputResets(repository, partySettlements, clock);
    ReflectionTestUtils.setField(period, "id", PERIOD_ID);
    PartySettlement settled = mock(PartySettlement.class);
    when(settled.getLeaseId()).thenReturn(SETTLED_LEASE);
    when(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(PERIOD_ID))
        .thenReturn(List.of(settled));
  }

  private void incomplete(TargetEventPublication... publications) {
    when(repository.findIncompletePublications()).thenReturn(List.of(publications));
  }

  private static TargetEventPublication publication(
      Object event, String listener, Status status, Instant lastPublished) {
    TargetEventPublication p = mock(TargetEventPublication.class);
    when(p.getEvent()).thenReturn(event);
    when(p.getTargetIdentifier()).thenReturn(PublicationTargetIdentifier.of(listener));
    when(p.getStatus()).thenReturn(status);
    when(p.getLastPublicationDate()).thenReturn(lastPublished);
    return p;
  }

  private static TargetEventPublication toListener(Object event) {
    return publication(event, LISTENER, Status.PUBLISHED, NOW.minusSeconds(2));
  }

  @Test
  @DisplayName("2.3.3: a pending change of the same property and year keeps the release waiting")
  void sameProperty() {
    incomplete(toListener(new CostDataChangedEvent(7L, 2025)));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(toListener(new PropertyChangedEvent(7L)));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(toListener(new RentalUnitChangedEvent(1L, 7L)));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(toListener(new LeaseChangedEvent(99L, 7L, LocalDate.of(2025, 1, 1))));
    assertThat(pending.anyFor(period)).isTrue();
  }

  @Test
  @DisplayName(
      "2.3.3: pending changes of other properties, years or leases don't block the release")
  void otherProperty() {
    incomplete(
        toListener(new CostDataChangedEvent(8L, 2025)),
        toListener(new CostDataChangedEvent(7L, 2024)),
        toListener(new PropertyChangedEvent(8L)),
        toListener(new RentalUnitChangedEvent(1L, 8L)),
        toListener(new LeaseChangedEvent(99L, 8L, LocalDate.of(2025, 1, 1))),
        toListener(new LeaseChangedEvent(99L, null, LocalDate.of(2025, 1, 1))),
        toListener(new LedgerChangedEvent(99L, YearMonth.of(2025, 3))));
    assertThat(pending.anyFor(period)).isFalse();
  }

  @Test
  @DisplayName(
      "2.3.3: lease and ledger changes of a lease settled in the period count, whatever property"
          + " they name (its units may have moved)")
  void settledLease() {
    incomplete(toListener(new LedgerChangedEvent(SETTLED_LEASE, YearMonth.of(2025, 3))));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(toListener(new LeaseChangedEvent(SETTLED_LEASE, 8L, LocalDate.of(2025, 1, 1))));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(toListener(new LeaseChangedEvent(SETTLED_LEASE, null, LocalDate.of(2025, 1, 1))));
    assertThat(pending.anyFor(period)).isTrue();
  }

  @Test
  @DisplayName(
      "2.3.3: other listeners, failed publications and those older than the in-flight time don't"
          + " count")
  void otherListenerFailedOrStale() {
    CostDataChangedEvent change = new CostDataChangedEvent(7L, 2025);
    incomplete(
        publication(change, "de.immomaster.reporting.Other.on(Object)", Status.PUBLISHED, NOW),
        publication(change, LISTENER, Status.FAILED, NOW),
        publication(
            change,
            LISTENER,
            Status.PUBLISHED,
            NOW.minus(PendingInputResets.IN_FLIGHT).minus(Duration.ofSeconds(1))));
    assertThat(pending.anyFor(period)).isFalse();
  }

  @Test
  @DisplayName("2.3.3: processing and resubmitted publications are still on their way")
  void processingOrResubmitted() {
    CostDataChangedEvent change = new CostDataChangedEvent(7L, 2025);
    incomplete(publication(change, LISTENER, Status.PROCESSING, NOW));
    assertThat(pending.anyFor(period)).isTrue();
    incomplete(publication(change, LISTENER, Status.RESUBMITTED, NOW));
    assertThat(pending.anyFor(period)).isTrue();
  }

  @Test
  @DisplayName("2.3.3: an event that could not be read is assumed to matter")
  void unreadable() {
    incomplete(toListener(null));
    assertThat(pending.anyFor(period)).isTrue();
  }
}
