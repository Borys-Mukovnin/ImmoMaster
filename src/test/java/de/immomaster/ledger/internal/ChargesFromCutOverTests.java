package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cut-over month of the charges with the shipped default, January 2025 (decision
 * 2026-12-03-ledger-charges-from-cut-over); every test is rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/ledger/monthly-charges.sql")
class ChargesFromCutOverTests {

  private static final long RUNNING_LEASE = 9922;
  private static final long ENDED_LEASE = 9923;

  @Autowired MonthlyChargeService service;
  @Autowired CorrectionService corrections;
  @Autowired ChargeRepository charges;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("F-20, F-83: a lease from 2019 gets its first charge for January 2025, in full")
  void noChargesBeforeTheCutOver() {
    startRunningLeaseIn2019();

    assertThat(service.generateFor(RUNNING_LEASE, YearMonth.of(2025, 3))).isEqualTo(3);

    assertThat(charges.findByLease(RUNNING_LEASE))
        .extracting(Charge::getMonth)
        .containsExactly(YearMonth.of(2025, 1), YearMonth.of(2025, 2), YearMonth.of(2025, 3));
    assertThat(charges.findByLease(RUNNING_LEASE).getFirst().getDueDate())
        .as("third working day, not the lease start")
        .isEqualTo(LocalDate.of(2025, 1, 6));
  }

  @Test
  @DisplayName("F-20, F-83: a lease that ended before the cut-over gets no charges")
  void endedBeforeTheCutOver() {
    assertThat(service.generateFor(ENDED_LEASE, YearMonth.of(2025, 12))).isZero();
    assertThat(charges.findByLease(ENDED_LEASE)).isEmpty();
  }

  @Test
  @DisplayName("F-11, F-83: a lease change effective before the cut-over adds no earlier months")
  void changeBeforeTheCutOver() {
    startRunningLeaseIn2019();

    assertThat(corrections.apply(RUNNING_LEASE, LocalDate.of(2019, 1, 1))).isZero();

    assertThat(charges.findByLease(RUNNING_LEASE))
        .isNotEmpty()
        .allMatch(c -> !c.getMonth().isBefore(YearMonth.of(2025, 1)));
  }

  private void startRunningLeaseIn2019() {
    LocalDate start = LocalDate.of(2019, 1, 1);
    jdbc.update("UPDATE lease SET start_date = ? WHERE id = ?", start, RUNNING_LEASE);
    jdbc.update("UPDATE lease_unit SET valid_from = ? WHERE lease_id = ?", start, RUNNING_LEASE);
    jdbc.update(
        "UPDATE condition_period SET valid_from = ? WHERE lease_id = ?", start, RUNNING_LEASE);
  }
}
