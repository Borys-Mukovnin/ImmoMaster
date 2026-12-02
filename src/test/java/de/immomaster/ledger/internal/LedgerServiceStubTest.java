package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.SettlementBooking;
import java.time.LocalDate;
import java.time.Year;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LedgerServiceStubTest {

  private final LedgerService stub = new LedgerServiceStub();
  private final LocalDate today = LocalDate.of(2026, 12, 1);

  @Test
  @DisplayName("F-25/F-43: stub names the implementing issue instead of returning wrong data")
  void settlementMethodsPointToImplementationIssue() {
    assertThatThrownBy(() -> stub.prepaymentsFor(1, DateRange.ofYear(2025)))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("#17");
    SettlementBooking booking =
        new SettlementBooking(1, 1, 1, DateRange.ofYear(2025), Money.ZERO, today);
    assertThatThrownBy(() -> stub.bookSettlementResult(booking)).hasMessageContaining("#17");
  }

  @Test
  @DisplayName("F-61/F-62: stub names the implementing issue instead of returning wrong data")
  void reportingMethodsPointToImplementationIssue() {
    assertThatThrownBy(() -> stub.balancesFor(1, today)).hasMessageContaining("#15");
    assertThatThrownBy(() -> stub.arrearsFor(1, today)).hasMessageContaining("#15");
    assertThatThrownBy(() -> stub.arrearsOfProperty(1, today)).hasMessageContaining("#15");
    assertThatThrownBy(() -> stub.incomeByMonth(1, Year.of(2025))).hasMessageContaining("#15");
    assertThatThrownBy(() -> stub.unassignedPaymentsByMonth(Year.of(2025)))
        .hasMessageContaining("#15");
  }
}
