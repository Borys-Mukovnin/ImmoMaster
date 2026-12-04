package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import de.immomaster.settlement.SettlementStatus;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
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
  @Autowired PartySettlementRepository partySettlements;
  @Autowired JdbcTemplate jdbc;

  private long propertyId;
  private long periodId;
  private Long leaseId;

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
    // Envers delete rows keep only the id, so party settlement audit rows are matched by id
    String partyIds =
        "SELECT id FROM party_settlement_aud WHERE settlement_period_id = ?"
            + " UNION SELECT id FROM party_settlement WHERE settlement_period_id = ?";
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM settlement_period_aud WHERE id = ?"
                + " UNION SELECT rev FROM party_settlement_aud WHERE id IN ("
                + partyIds
                + ")",
            Integer.class,
            periodId,
            periodId,
            periodId);
    jdbc.update(
        "DELETE FROM party_settlement_aud WHERE id IN (" + partyIds + ")", periodId, periodId);
    jdbc.update("DELETE FROM party_settlement WHERE settlement_period_id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period_aud WHERE id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    if (leaseId != null) {
      jdbc.update("DELETE FROM lease WHERE id = ?", leaseId);
    }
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
  @DisplayName("F-40 / 2.3.3: a committed cost data or lease change resets the CALCULATED period")
  void eventsResetAfterCommit() {
    tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);

    setCalculated();
    tx.executeWithoutResult(
        s -> events.publishEvent(new LeaseChangedEvent(-1, propertyId, LocalDate.of(2025, 6, 1))));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(status()).isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "R-07 / 2.3.3: a committed change of the property or of a rental unit resets the CALCULATED"
          + " period")
  void masterDataEventsResetAfterCommit() {
    tx.executeWithoutResult(s -> events.publishEvent(new PropertyChangedEvent(propertyId)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);

    setCalculated();
    tx.executeWithoutResult(s -> events.publishEvent(new RentalUnitChangedEvent(-1, propertyId)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(status()).isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName("F-40 / 2.3.3: a committed ledger change resets the period that settles the lease")
  void ledgerEventResetsAfterCommit() {
    leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-LISTENER-1', 'RESIDENTIAL', DATE '2020-01-01') RETURNING id",
            Long.class);
    tx.executeWithoutResult(s ->
        partySettlements.save(
            new PartySettlement(
                periods.findById(periodId).orElseThrow(),
                leaseId,
                DateRange.ofYear(2025),
                (int) DateRange.ofYear(2025).days(),
                Money.of("100.00"),
                Money.of("120.00"),
                Money.of("120.00"),
                Money.of("20.00"))));

    tx.executeWithoutResult(
        s -> events.publishEvent(new LedgerChangedEvent(leaseId, YearMonth.of(2025, 3))));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId)).isEmpty();
  }
}
