package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.settlement.SettlementStatus;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec 2.3.3: the listeners react to events after the publishing transaction commits, so this test
 * commits for real and removes its data afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PeriodResetListenerTests {

  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate tx;
  @Autowired SettlementPeriodRepository periods;
  @Autowired JdbcTemplate jdbc;

  private long propertyId;
  private long periodId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Listener', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    periodId =
        tx.execute(status -> {
          SettlementPeriod period = new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025));
          period.setStatus(SettlementStatus.CALCULATED);
          return periods.save(period).getId();
        });
  }

  @AfterEach
  void cleanUp() {
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM settlement_period_aud WHERE id = ?", Integer.class, periodId);
    jdbc.update("DELETE FROM settlement_period_aud WHERE id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    for (Integer rev : revs) {
      jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
    }
  }

  private SettlementStatus status() {
    return periods.findById(periodId).orElseThrow().getStatus();
  }

  private void setCalculated() {
    tx.executeWithoutResult(
        s -> periods.findById(periodId).orElseThrow().setStatus(SettlementStatus.CALCULATED));
  }

  @Test
  @DisplayName("2.3.3: a committed cost data or lease change resets the CALCULATED period")
  void eventsResetAfterCommit() {
    tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);

    setCalculated();
    tx.executeWithoutResult(
        s -> events.publishEvent(new LeaseChangedEvent(-1, propertyId, LocalDate.of(2025, 6, 1))));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(status()).isEqualTo(SettlementStatus.OPEN);
  }
}
