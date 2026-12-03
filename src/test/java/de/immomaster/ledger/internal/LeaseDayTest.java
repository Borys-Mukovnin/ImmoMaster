package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.PartyRole;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** F-23: which parties and units the account pages show at a reference date. */
class LeaseDayTest {

  private static final LocalDate START = LocalDate.of(2025, 1, 1);
  private static final LocalDate CHANGE = LocalDate.of(2025, 6, 30);
  private static final LocalDate END = LocalDate.of(2025, 12, 31);

  @Test
  @DisplayName("F-23: the day is the reference date, limited to the lease term")
  void within() {
    LeaseSummary lease = new LeaseSummary(1, "V-1", LeaseType.RESIDENTIAL, 1L, START, END, false);

    assertThat(LeaseDay.within(lease, START.minusDays(1))).isEqualTo(START);
    assertThat(LeaseDay.within(lease, CHANGE)).isEqualTo(CHANGE);
    assertThat(LeaseDay.within(lease, END.plusDays(1))).isEqualTo(END);
  }

  @Test
  @DisplayName("F-23/F-12: parties of the day, main tenant first; the old ones until the change")
  void partyChange() {
    List<LeasePartySummary> parties =
        List.of(
            new LeasePartySummary(1, PartyRole.MAIN_TENANT, START, CHANGE),
            new LeasePartySummary(2, PartyRole.CO_TENANT, START, null),
            new LeasePartySummary(3, PartyRole.MAIN_TENANT, CHANGE.plusDays(1), null));

    assertThat(LeaseDay.personIds(parties, CHANGE)).containsExactly(1L, 2L);
    assertThat(LeaseDay.personIds(parties, CHANGE.plusDays(1))).containsExactly(3L, 2L);
  }

  @Test
  @DisplayName("F-23: without an entry on the day, the last ones before it are shown")
  void lastOnes() {
    DateRange first = DateRange.of(START, CHANGE.minusDays(10));
    DateRange second = DateRange.of(START, CHANGE);

    assertThat(LeaseDay.validOrLast(List.of(first, second), Function.identity(), END))
        .containsExactly(second);
    assertThat(LeaseDay.validOrLast(List.<DateRange>of(), Function.identity(), END)).isEmpty();
  }
}
