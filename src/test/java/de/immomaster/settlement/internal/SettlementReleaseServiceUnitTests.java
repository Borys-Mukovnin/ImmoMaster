package de.immomaster.settlement.internal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.SettlementBooking;
import de.immomaster.settlement.SettlementStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/** The ledger calls of a (re-)release (F-25, F-46), with mocked repositories and ledger. */
class SettlementReleaseServiceUnitTests {

  private static final long PERIOD_ID = 7;
  private static final long STAYS = 1;
  private static final long DROPPED = 2;

  private final SettlementPeriodRepository periods = mock(SettlementPeriodRepository.class);
  private final PartySettlementRepository parties = mock(PartySettlementRepository.class);
  private final LedgerService ledger = mock(LedgerService.class);
  private SettlementReleaseServiceImpl service;
  private SettlementPeriod period;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(Instant.parse("2026-12-31T23:30:00Z"), ZoneId.of("UTC"));
    service =
        new SettlementReleaseServiceImpl(
            periods,
            parties,
            mock(PeriodResetService.class),
            mock(PendingInputResets.class),
            ledger,
            mock(ApplicationEventPublisher.class),
            clock);
    period = new SettlementPeriod(9, 2025, DateRange.ofYear(2025));
    when(periods.findById(PERIOD_ID)).thenReturn(Optional.of(period));
    PartySettlement party =
        new PartySettlement(
            period,
            STAYS,
            DateRange.ofYear(2025),
            365,
            Money.of("1000"),
            Money.of("900"),
            Money.of("1200"),
            Money.of("-100"));
    when(parties.findBySettlementPeriodIdOrderByLeaseIdAsc(PERIOD_ID)).thenReturn(List.of(party));
    when(parties.findLeaseIdsEverSettled(PERIOD_ID)).thenReturn(List.of(DROPPED, STAYS));
  }

  private void calculated() {
    period.setStatus(SettlementStatus.CALCULATED);
    period.recordControlTotals(true);
  }

  @Test
  @DisplayName("F-25: the booking is due 30 days after the release day in Berlin")
  void firstReleaseBooksOnly() {
    calculated();

    service.release(PERIOD_ID, 0);

    // 23:30 UTC on 31.12. is already 01.01.2027 in Berlin
    verify(ledger)
        .bookSettlementResult(
            new SettlementBooking(
                STAYS,
                PERIOD_ID,
                1,
                DateRange.ofYear(2025),
                Money.of("-100"),
                LocalDate.of(2027, 1, 31)));
    verify(ledger, never()).reverseSettlementResult(anyLong(), anyLong(), anyInt());
  }

  @Test
  @DisplayName("F-25/F-46: a re-release reverses the booking of a lease that is no longer settled")
  void reReleaseReversesDroppedLease() {
    calculated();
    period.markReleased(Instant.EPOCH, "clerk");
    period.setStatus(SettlementStatus.OPEN);
    calculated();

    service.release(PERIOD_ID, 0);

    verify(ledger).bookSettlementResult(any(SettlementBooking.class));
    verify(ledger).reverseSettlementResult(DROPPED, PERIOD_ID, 2);
    verify(ledger, never()).reverseSettlementResult(STAYS, PERIOD_ID, 2);
  }
}
