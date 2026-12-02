package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MonthlyChargeJobTest {

  @Test
  @DisplayName("F-20: one failing lease does not stop the run; it is retried next time")
  void failureOfOneLeaseIsIsolated() {
    YearMonth month = YearMonth.of(2026, 1);
    MonthlyChargeService service = mock(MonthlyChargeService.class);
    when(service.leasesUpTo(month)).thenReturn(List.of(1L, 2L, 3L));
    when(service.generateFor(1L, month)).thenReturn(2);
    when(service.generateFor(2L, month)).thenThrow(new IllegalStateException("broken"));
    when(service.generateFor(3L, month)).thenReturn(1);

    int months = new MonthlyChargeJob(service).runUpTo(month);

    assertThat(months).isEqualTo(3);
    verify(service).generateFor(3L, month);
    verify(service).logRun(month, 3, 3, 1);
  }
}
