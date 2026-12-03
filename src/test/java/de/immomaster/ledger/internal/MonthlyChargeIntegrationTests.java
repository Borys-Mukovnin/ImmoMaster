package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * F-20 monthly charges on {@code ledger/monthly-charges.sql}. Committed, because the lease listener
 * runs after commit; every test uses its own lease and the data is removed after the class.
 */
@SpringBootTest(properties = "immomaster.ledger.charges-from=2024-01")
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
@Sql(scripts = "/ledger/monthly-charges.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@Sql(
    scripts = "/ledger/monthly-charges-cleanup.sql",
    executionPhase = Sql.ExecutionPhase.AFTER_TEST_CLASS)
class MonthlyChargeIntegrationTests {

  private static final YearMonth DEC_2025 = YearMonth.of(2025, 12);

  @Autowired MonthlyChargeService service;
  @Autowired ChargeRepository charges;
  @Autowired ApplicationEventPublisher publisher;
  @Autowired TransactionTemplate transactions;
  @Autowired ApplicationEvents events;

  @Test
  @DisplayName(
      "T-17: base rent 360 -> 385 from 01.11.2025 gives base-rent charges of 4,370.00 € in 2025")
  void t17BaseRentChange() {
    assertThat(service.generateFor(9921, DEC_2025)).isEqualTo(12);

    List<Charge> all = charges.findByLease(9921);
    assertThat(sum(all, ChargeType.BASE_RENT)).isEqualTo(Money.of("4370.00"));
    assertThat(all).hasSize(36).allMatch(c -> c.getOrigin() == ChargeOrigin.MONTHLY);
    assertThat(all)
        .filteredOn(c -> c.getMonth().equals(YearMonth.of(2025, 11)))
        .extracting(Charge::getChargeType, Charge::getAmount, Charge::getDueDate)
        .containsExactlyInAnyOrder(
            tuple(ChargeType.BASE_RENT, Money.of("385"), LocalDate.of(2025, 11, 5)),
            tuple(ChargeType.ADDITIONAL_RENT, Money.of("57.50"), LocalDate.of(2025, 11, 5)),
            tuple(ChargeType.PREPAYMENT_OPERATING, Money.of("110"), LocalDate.of(2025, 11, 5)));
    assertThat(events.stream(LedgerChangedEvent.class).filter(e -> e.leaseId() == 9921))
        .hasSize(12);
  }

  @Test
  @DisplayName("F-20: a lease from Sat 15.03.2025 pays 17/31 in March, due Mon 17.03.")
  void partialFirstMonth() {
    service.generateFor(9922, YearMonth.of(2025, 4));

    assertThat(charges.findByLease(9922))
        .as("other tests of this lease may add later months")
        .filteredOn(c -> !c.getMonth().isAfter(YearMonth.of(2025, 4)))
        .extracting(Charge::getMonth, Charge::getAmount, Charge::getDueDate)
        .containsExactly(
            tuple(YearMonth.of(2025, 3), Money.of("274.19"), LocalDate.of(2025, 3, 17)),
            tuple(YearMonth.of(2025, 4), Money.of("500"), LocalDate.of(2025, 4, 3)));
  }

  @Test
  @DisplayName(
      "F-20: no charges after the lease end; leap-year February and the last month prorated")
  void endedLease() {
    assertThat(service.generateFor(9923, DEC_2025)).isEqualTo(5);

    assertThat(charges.findByLease(9923))
        .extracting(Charge::getMonth, Charge::getAmount)
        .containsExactly(
            tuple(YearMonth.of(2024, 2), Money.of("150.00")),
            tuple(YearMonth.of(2024, 3), Money.of("290")),
            tuple(YearMonth.of(2024, 4), Money.of("290")),
            tuple(YearMonth.of(2024, 5), Money.of("290")),
            // 290 × 10 / 30 = 96.666… → 96.67
            tuple(YearMonth.of(2024, 6), Money.of("96.67")));
  }

  @Test
  @DisplayName("F-20: generation is idempotent and catches up only missing months; drafts get none")
  void idempotentCatchUp() {
    assertThat(service.generateFor(9922, YearMonth.of(2025, 5))).as("first run").isPositive();
    int before = charges.findByLease(9922).size();

    assertThat(service.generateFor(9922, YearMonth.of(2025, 5))).as("second run").isZero();
    assertThat(charges.findByLease(9922)).hasSize(before);
    assertThat(service.generateFor(9922, YearMonth.of(2025, 7))).as("two new months").isEqualTo(2);

    assertThat(service.generateFor(9924, DEC_2025)).isZero();
    assertThat(charges.findByLease(9924)).isEmpty();
    assertThat(service.generateFor(-1, DEC_2025)).isZero();
    assertThat(service.leasesUpTo(DEC_2025)).contains(9921L, 9922L, 9923L).doesNotContain(9924L);
  }

  @Test
  @DisplayName("F-20: a LeaseChangedEvent creates the lease's charges up to the current month")
  void leaseChangedEventGeneratesCharges() {
    transactions.executeWithoutResult(status ->
        publisher.publishEvent(new LeaseChangedEvent(9925, 9901L, LocalDate.of(2026, 1, 1))));

    YearMonth now = service.currentMonth();
    long expectedMonths = YearMonth.of(2026, 1).until(now, ChronoUnit.MONTHS) + 1;
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(charges.findByLease(9925)).hasSize((int) expectedMonths));
    assertThat(charges.findByLease(9925))
        .first()
        .satisfies(c -> {
          assertThat(c.getMonth()).isEqualTo(YearMonth.of(2026, 1));
          assertThat(c.getDueDate()).isEqualTo(LocalDate.of(2026, 1, 6));
          assertThat(c.getCreatedBy()).isEqualTo("system");
        });
  }

  private static Money sum(List<Charge> list, ChargeType type) {
    return Money.sum(
        list.stream().filter(c -> c.getChargeType() == type).map(Charge::getAmount).toList());
  }
}
