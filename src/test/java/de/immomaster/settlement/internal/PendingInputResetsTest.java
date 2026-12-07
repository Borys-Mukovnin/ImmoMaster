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
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.core.EventPublicationRepository;
import org.springframework.modulith.events.core.PublicationTargetIdentifier;
import org.springframework.modulith.events.core.TargetEventPublication;

/** Which pending input changes keep a release of a period waiting (2.3.3, F-46, decision #264). */
class PendingInputResetsTest {

  private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");
  private static final PublicationTargetIdentifier LISTENER =
      PublicationTargetIdentifier.of(
          InputDataChangeListener.class.getName()
              + ".on(de.immomaster.costs.CostDataChangedEvent)");

  private final EventPublicationRepository repository = mock(EventPublicationRepository.class);
  private PendingInputResets pending;
  private final SettlementPeriod period = new SettlementPeriod(7L, 2025, DateRange.ofYear(2025));

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    ObjectProvider<Clock> clock = mock(ObjectProvider.class);
    when(clock.getIfAvailable(any())).thenReturn(Clock.fixed(NOW, ZoneOffset.UTC));
    pending = new PendingInputResets(repository, clock);
  }

  private void published(TargetEventPublication... publications) {
    when(repository.findByStatus(EventPublication.Status.PUBLISHED))
        .thenReturn(List.of(publications));
  }

  private static TargetEventPublication toListener(Object event) {
    return TargetEventPublication.of(event, LISTENER, NOW.minusSeconds(2));
  }

  @Test
  @DisplayName("2.3.3: a pending change of the same property and year keeps the release waiting")
  void sameProperty() {
    published(toListener(new CostDataChangedEvent(7L, 2025)));
    assertThat(pending.anyFor(period)).isTrue();
  }

  @Test
  @DisplayName("2.3.3: pending changes of other properties or years don't block the release")
  void otherProperty() {
    published(
        toListener(new CostDataChangedEvent(8L, 2025)),
        toListener(new CostDataChangedEvent(7L, 2024)),
        toListener(new PropertyChangedEvent(8L)),
        toListener(new RentalUnitChangedEvent(1L, 8L)),
        toListener(new LeaseChangedEvent(1L, 8L, LocalDate.of(2025, 1, 1))));
    assertThat(pending.anyFor(period)).isFalse();
  }

  @Test
  @DisplayName(
      "2.3.3: changes that name only a lease (ledger, lease without property) always count")
  void onlyLease() {
    published(toListener(new LedgerChangedEvent(1L, YearMonth.of(2025, 3))));
    assertThat(pending.anyFor(period)).isTrue();
    published(toListener(new LeaseChangedEvent(1L, null, LocalDate.of(2025, 1, 1))));
    assertThat(pending.anyFor(period)).isTrue();
  }

  @Test
  @DisplayName(
      "2.3.3: publications to other listeners and those older than the in-flight time don't count")
  void otherListenerOrStale() {
    published(
        TargetEventPublication.of(
            new CostDataChangedEvent(7L, 2025),
            PublicationTargetIdentifier.of("de.immomaster.reporting.Other.on(Object)"),
            NOW),
        TargetEventPublication.of(
            new CostDataChangedEvent(7L, 2025),
            LISTENER,
            NOW.minus(PendingInputResets.IN_FLIGHT).minus(Duration.ofSeconds(1))));
    assertThat(pending.anyFor(period)).isFalse();
  }

  @Test
  @DisplayName("2.3.3: a resubmitted publication is still on its way")
  void resubmitted() {
    when(repository.findByStatus(EventPublication.Status.RESUBMITTED))
        .thenReturn(List.of(toListener(new PropertyChangedEvent(7L))));
    assertThat(pending.anyFor(period)).isTrue();
  }
}
