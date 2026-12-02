package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.internal.Allocator.Allocation;
import de.immomaster.ledger.internal.Allocator.ChargeRow;
import de.immomaster.ledger.internal.Allocator.PaymentRow;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AllocatorTest {

  private static final YearMonth OCT = YearMonth.of(2025, 10);
  private static final YearMonth NOV = YearMonth.of(2025, 11);
  private static final LocalDate OCT_DUE = LocalDate.of(2025, 10, 6);
  private static final LocalDate NOV_DUE = LocalDate.of(2025, 11, 5);
  private static final List<ChargeType> E03 = Allocator.DEFAULT_ORDER;

  private static final ChargeRow OCT_BASE = charge(1, OCT, ChargeType.BASE_RENT, OCT_DUE, "500");
  private static final ChargeRow OCT_PREP =
      charge(2, OCT, ChargeType.PREPAYMENT_OPERATING, OCT_DUE, "150");
  private static final ChargeRow NOV_BASE = charge(3, NOV, ChargeType.BASE_RENT, NOV_DUE, "500");
  private static final ChargeRow NOV_PREP =
      charge(4, NOV, ChargeType.PREPAYMENT_OPERATING, NOV_DUE, "150");

  @Test
  @DisplayName("T-20: 600 € without designation pays the prepayment 150 € first, base rent 450 €")
  void t20WithoutDesignation() {
    Result result =
        Allocator.allocate(
            List.of(OCT_BASE, OCT_PREP), List.of(payment(10, "2025-10-06", "600", null)), E03);

    assertThat(result.allocations())
        .extracting(Allocation::chargeId, Allocation::amount)
        .containsExactly(tuple(2L, Money.of("150")), tuple(1L, Money.of("450")));
    assertThat(result.open().get(1L)).as("arrears 50 € base rent").isEqualTo(Money.of("50"));
    assertThat(result.open().get(2L)).isEqualTo(Money.ZERO);
    assertThat(result.unallocated().get(10L)).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("T-20: with designation 'Kaltmiete' 600 € pays base rent 500 €, prepayment 100 €")
  void t20WithDesignation() {
    Result result =
        Allocator.allocate(
            List.of(OCT_BASE, OCT_PREP),
            List.of(payment(10, "2025-10-06", "600", ChargeType.BASE_RENT)),
            E03);

    assertThat(result.allocations())
        .extracting(Allocation::chargeId, Allocation::amount)
        .containsExactly(tuple(1L, Money.of("500")), tuple(2L, Money.of("100")));
    assertThat(result.open().get(2L)).isEqualTo(Money.of("50"));
  }

  @Test
  @DisplayName("F-22/E-03: several months: the oldest due charges first, a new month only after")
  void oldestMonthFirst() {
    Result result =
        Allocator.allocate(
            List.of(NOV_BASE, NOV_PREP, OCT_BASE, OCT_PREP),
            List.of(payment(10, "2025-11-10", "800", null)),
            E03);

    assertThat(result.allocations())
        .extracting(Allocation::chargeId, Allocation::amount)
        .containsExactly(
            tuple(2L, Money.of("150")), tuple(1L, Money.of("500")), tuple(4L, Money.of("150")));
    assertThat(result.open().get(3L)).isEqualTo(Money.of("500"));
  }

  @Test
  @DisplayName("F-22/UC-07 3a: an overpayment stays as credit and settles the next month's charges")
  void creditCarriedForward() {
    List<PaymentRow> payments = List.of(payment(10, "2025-10-06", "1000", null));

    Result october = Allocator.allocate(List.of(OCT_BASE, OCT_PREP), payments, E03);
    assertThat(october.unallocated().get(10L)).isEqualTo(Money.of("350"));

    Result november =
        Allocator.allocate(List.of(OCT_BASE, OCT_PREP, NOV_BASE, NOV_PREP), payments, E03);
    assertThat(november.unallocated().get(10L)).isEqualTo(Money.ZERO);
    assertThat(november.open().get(4L)).isEqualTo(Money.ZERO);
    assertThat(november.open().get(3L)).isEqualTo(Money.of("300"));
  }

  @Test
  @DisplayName("F-22/BR-09: a negative correction reduces its month's charge; the rest is a credit")
  void negativeCorrections() {
    ChargeRow reduce = charge(5, OCT, ChargeType.BASE_RENT, LocalDate.of(2025, 12, 3), "-100");
    Result reduced =
        Allocator.allocate(
            List.of(OCT_BASE, OCT_PREP, reduce),
            List.of(payment(10, "2025-10-06", "550", null)),
            E03);
    assertThat(reduced.allocations())
        .extracting(Allocation::chargeId, Allocation::amount)
        .containsExactly(tuple(2L, Money.of("150")), tuple(1L, Money.of("400")));
    assertThat(reduced.open().get(1L)).isEqualTo(Money.ZERO);

    // -700 on a base rent of 500: 200 € credit, available from the correction's due date.
    ChargeRow credit = charge(6, OCT, ChargeType.BASE_RENT, LocalDate.of(2025, 11, 1), "-700");
    Result withCredit =
        Allocator.allocate(List.of(OCT_BASE, OCT_PREP, NOV_BASE, NOV_PREP, credit), List.of(), E03);
    assertThat(withCredit.open().get(1L)).isEqualTo(Money.ZERO);
    assertThat(withCredit.open().get(2L))
        .as("credit settles the oldest open charge")
        .isEqualTo(Money.ZERO);
    assertThat(withCredit.open().get(4L)).isEqualTo(Money.of("100"));
    assertThat(withCredit.allocations()).isEmpty();
  }

  @Test
  @DisplayName("E-03: the order is a system parameter; unknown names fall back to the default")
  void orderParameter() {
    List<ChargeType> baseFirst = Allocator.order(List.of("BASE_RENT", "ADDITIONAL_RENT"));
    assertThat(baseFirst).startsWith(ChargeType.BASE_RENT, ChargeType.ADDITIONAL_RENT).hasSize(6);
    assertThat(Allocator.order(List.of("BASE_RENT", "KAUTION"))).isEqualTo(E03);

    Result result =
        Allocator.allocate(
            List.of(OCT_BASE, OCT_PREP),
            List.of(payment(10, "2025-10-06", "600", null)),
            baseFirst);
    assertThat(result.allocations())
        .extracting(Allocation::chargeId, Allocation::amount)
        .containsExactly(tuple(1L, Money.of("500")), tuple(2L, Money.of("100")));
  }

  private static ChargeRow charge(
      long id, YearMonth month, ChargeType type, LocalDate due, String amount) {
    return new ChargeRow(id, month, type, due, Money.of(amount));
  }

  private static PaymentRow payment(long id, String date, String amount, ChargeType designation) {
    return new PaymentRow(id, LocalDate.parse(date), Money.of(amount), designation);
  }
}
