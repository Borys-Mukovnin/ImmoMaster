package de.immomaster.settlement.internal;

import static de.immomaster.settlement.SettlementStatus.CALCULATED;
import static de.immomaster.settlement.SettlementStatus.CLOSED;
import static de.immomaster.settlement.SettlementStatus.OPEN;
import static de.immomaster.settlement.SettlementStatus.RELEASED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.settlement.SettlementStatus;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PeriodStatusTransitionsTests {

  @Test
  @DisplayName(
      "F-40/F-46: only OPEN → CALCULATED → RELEASED → CLOSED, the reset and the reopen are allowed")
  void allowedTransitions() {
    Set<String> allowed =
        Set.of(
            "OPEN>CALCULATED",
            "CALCULATED>OPEN",
            "CALCULATED>RELEASED",
            "RELEASED>CLOSED",
            "RELEASED>OPEN",
            "CLOSED>OPEN");
    for (SettlementStatus from : SettlementStatus.values()) {
      for (SettlementStatus to : SettlementStatus.values()) {
        assertThat(PeriodStatusTransitions.isAllowed(from, to))
            .as(from + " -> " + to)
            .isEqualTo(allowed.contains(from + ">" + to));
      }
    }
  }

  @Test
  @DisplayName("F-40: a forbidden transition is rejected with a German message")
  void rejectsWithGermanMessage() {
    assertThatThrownBy(() -> PeriodStatusTransitions.require(OPEN, RELEASED))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("„Offen“")
        .hasMessageContaining("„Freigegeben“");
    // a closed period can only be reopened
    for (SettlementStatus to : EnumSet.of(CALCULATED, RELEASED, CLOSED)) {
      assertThatThrownBy(() -> PeriodStatusTransitions.require(CLOSED, to))
          .isInstanceOf(BusinessException.class);
    }
  }

  @Test
  @DisplayName("F-40: change applies an allowed status and leaves a rejected one unchanged")
  void change() {
    SettlementPeriod period = new SettlementPeriod(1, 2025, DateRange.ofYear(2025));
    PeriodStatusTransitions.change(period, CALCULATED);
    assertThat(period.getStatus()).isEqualTo(CALCULATED);
    assertThatThrownBy(() -> PeriodStatusTransitions.change(period, CLOSED))
        .isInstanceOf(BusinessException.class);
    assertThat(period.getStatus()).isEqualTo(CALCULATED);
    PeriodStatusTransitions.change(period, OPEN);
    assertThat(period.getStatus()).isEqualTo(OPEN);
  }
}
