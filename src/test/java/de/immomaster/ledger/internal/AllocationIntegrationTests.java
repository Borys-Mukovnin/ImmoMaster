package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** F-22 allocation through the real services on {@code ledger/allocation.sql}; rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@Sql("/ledger/allocation.sql")
@WithMockUser(roles = "CLERK")
class AllocationIntegrationTests {

  private static final long LEASE = 8121;
  private static final LocalDate OCT_6 = LocalDate.of(2025, 10, 6);

  @Autowired MonthlyChargeService chargeService;
  @Autowired PaymentService paymentService;
  @Autowired AllocationService allocationService;
  @Autowired ChargeRepository charges;
  @Autowired PaymentAllocationRepository allocations;
  @Autowired ApplicationEvents events;

  @BeforeEach
  void october() {
    chargeService.generateFor(LEASE, YearMonth.of(2025, 10));
  }

  @Test
  @DisplayName("T-20: payment 600 € without designation: prepayment 150 €, base rent 450 €")
  void t20() {
    long payment = paymentService.record(input("600", null));

    assertThat(allocatedByType(payment))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                ChargeType.PREPAYMENT_OPERATING, Money.of("150"),
                ChargeType.BASE_RENT, Money.of("450")));
    assertThat(events.stream(LedgerChangedEvent.class))
        .contains(new LedgerChangedEvent(LEASE, YearMonth.of(2025, 10)));
  }

  @Test
  @DisplayName("T-20: designation 'Kaltmiete' gives base rent 500 €, prepayment 100 €; changeable")
  void t20WithDesignation() {
    long payment = paymentService.record(input("600", ChargeType.BASE_RENT));
    assertThat(allocatedByType(payment))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                ChargeType.BASE_RENT, Money.of("500"),
                ChargeType.PREPAYMENT_OPERATING, Money.of("100")));

    long version = paymentService.findById(payment).orElseThrow().version();
    paymentService.changeDesignation(payment, null, version);
    assertThat(allocatedByType(payment).get(ChargeType.BASE_RENT)).isEqualTo(Money.of("450"));
  }

  @Test
  @DisplayName("F-22/UC-07 3a: an overpayment settles the next month as soon as it is charged")
  void creditCarriedForward() {
    long payment = paymentService.record(input("1000", null));
    assertThat(sum(payment)).isEqualTo(Money.of("650"));

    chargeService.generateFor(LEASE, YearMonth.of(2025, 11));

    assertThat(sum(payment)).isEqualTo(Money.of("1000"));
    assertThat(allocations.findByLease(LEASE))
        .allSatisfy(a -> assertThat(a.getAmount().isPositive()).isTrue());
  }

  @Test
  @DisplayName("F-22: the preview shows the allocation without saving it")
  void preview() {
    AllocationPreview preview = allocationService.preview(LEASE, OCT_6, Money.of("700"), null);

    assertThat(preview.lines())
        .extracting(AllocationPreview.Line::type, AllocationPreview.Line::amount)
        .containsExactly(
            tuple(ChargeType.PREPAYMENT_OPERATING, Money.of("150")),
            tuple(ChargeType.BASE_RENT, Money.of("500")));
    assertThat(preview.credit()).isEqualTo(Money.of("50"));
    assertThat(allocations.findByLease(LEASE)).isEmpty();
  }

  @Test
  @DisplayName("F-22: invariants: per payment and per charge never more than its amount")
  void invariants() {
    paymentService.record(input("300", null));
    paymentService.record(input("500", ChargeType.PREPAYMENT_OPERATING));

    Map<Long, Money> perCharge =
        allocations.findByLease(LEASE).stream()
            .collect(
                Collectors.toMap(
                    PaymentAllocation::getChargeId, PaymentAllocation::getAmount, Money::plus));
    charges
        .findByLease(LEASE)
        .forEach(c ->
            assertThat(perCharge.getOrDefault(c.getId(), Money.ZERO).isGreaterThan(c.getAmount()))
                .isFalse());
    assertThat(Money.sum(List.copyOf(perCharge.values()))).isEqualTo(Money.of("650"));
  }

  private PaymentInput input(String amount, ChargeType designation) {
    return new PaymentInput(OCT_6, new BigDecimal(amount), null, null, LEASE, designation);
  }

  private Money sum(long payment) {
    return Money.sum(
        allocations.findByLease(LEASE).stream()
            .filter(a -> a.getPaymentId() == payment)
            .map(PaymentAllocation::getAmount)
            .toList());
  }

  private Map<ChargeType, Money> allocatedByType(long payment) {
    Map<Long, ChargeType> types =
        charges.findByLease(LEASE).stream()
            .collect(Collectors.toMap(Charge::getId, Charge::getChargeType));
    return allocations.findByLease(LEASE).stream()
        .filter(a -> a.getPaymentId() == payment)
        .collect(
            Collectors.toMap(
                a -> types.get(a.getChargeId()), PaymentAllocation::getAmount, Money::plus));
  }
}
