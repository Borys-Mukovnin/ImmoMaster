package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Allocation of a lease's payments to its charges (F-22), as a pure function so that it can be
 * recomputed at any time (corrections, designation changes) and previewed without saving.
 *
 * <ol>
 *   <li>Charges are netted per month and type (decision 2026-12-01-ledger-negative-charges, rules
 *       1–2): a negative charge reduces the positive charges of the same month and type, latest due
 *       date first. What stays negative is a <b>credit</b>, available from its due date.
 *   <li>Payments and credits are applied in the order they became available (payment date, credit
 *       due date), each to the open charges: oldest due date first, within a due date in the E-03
 *       order (prepayments, then additional rent, then base rent; a system parameter).
 *   <li>A payment designation (§ 366 Abs. 1 BGB) goes first to charges of that type, the rest
 *       follows the normal order.
 *   <li>What a payment can't settle stays unallocated: a credit that settles later charges as soon
 *       as they exist (UC-07 3a).
 * </ol>
 *
 * Only payment allocations are stored; credits reduce what is open without an allocation row.
 */
final class Allocator {

  /** E-03 default: prepayments first, then additional rent, then base rent; settlement last. */
  static final List<ChargeType> DEFAULT_ORDER =
      List.of(
          ChargeType.PREPAYMENT_OPERATING,
          ChargeType.PREPAYMENT_HEATING,
          ChargeType.PREPAYMENT_UTILITIES,
          ChargeType.ADDITIONAL_RENT,
          ChargeType.BASE_RENT,
          ChargeType.SETTLEMENT_BALANCE);

  private Allocator() {}

  /** A charge as the allocation sees it. */
  record ChargeRow(long id, YearMonth month, ChargeType type, LocalDate dueDate, Money amount) {}

  /** A payment of the lease; {@code designation} null = none. */
  record PaymentRow(long id, LocalDate date, Money amount, ChargeType designation) {}

  /** Part of a payment that settles a charge. */
  record Allocation(long paymentId, long chargeId, Money amount) {}

  /**
   * @param allocations per payment and charge, amounts > 0
   * @param unallocated per payment what is left (credit), 0 if fully allocated
   * @param open per charge what is still open after payments and credits
   * @param net per charge its amount after negative charges of the same month and type (0 for the
   *     negative charges themselves): what it really asks for
   */
  record Result(
      List<Allocation> allocations,
      Map<Long, Money> unallocated,
      Map<Long, Money> open,
      Map<Long, Money> net) {}

  static Result allocate(
      List<ChargeRow> charges, List<PaymentRow> payments, List<ChargeType> order) {
    Comparator<Slot> slotOrder =
        Comparator.comparing((Slot s) -> s.charge.dueDate())
            .thenComparingInt(s -> rank(order, s.charge.type()))
            .thenComparing(s -> s.charge.month())
            .thenComparingLong(s -> s.charge.id());

    // 1. Net per month and type: negatives reduce the latest-due positive charges first.
    Map<String, List<ChargeRow>> groups = new LinkedHashMap<>();
    for (ChargeRow charge : charges) {
      groups
          .computeIfAbsent(charge.month() + "/" + charge.type(), k -> new ArrayList<>())
          .add(charge);
    }
    List<Slot> slots = new ArrayList<>();
    List<Source> sources = new ArrayList<>();
    for (List<ChargeRow> group : groups.values()) {
      Money negative = Money.ZERO;
      LocalDate creditFrom = null;
      List<Slot> positive = new ArrayList<>();
      for (ChargeRow charge : group) {
        if (charge.amount().isNegative()) {
          negative = negative.plus(charge.amount().negate());
          if (creditFrom == null || charge.dueDate().isAfter(creditFrom)) {
            creditFrom = charge.dueDate();
          }
        } else if (charge.amount().isPositive()) {
          positive.add(new Slot(charge));
        }
      }
      positive.sort(
          Comparator.comparing((Slot s) -> s.charge.dueDate())
              .thenComparingLong(s -> s.charge.id())
              .reversed());
      for (Slot slot : positive) {
        Money take = min(negative, slot.open);
        slot.open = slot.open.minus(take);
        negative = negative.minus(take);
      }
      slots.addAll(positive);
      if (negative.isPositive()) {
        sources.add(new Source(null, creditFrom, negative, null));
      }
    }
    slots.sort(slotOrder);
    Map<Long, Money> net = new HashMap<>();
    for (Slot slot : slots) {
      net.put(slot.charge.id(), slot.open);
    }
    for (ChargeRow charge : charges) {
      net.putIfAbsent(charge.id(), Money.ZERO);
    }

    // 2. Payments and credits in the order they became available; credits first on the same day.
    for (PaymentRow payment : payments) {
      sources.add(
          new Source(payment.id(), payment.date(), payment.amount(), payment.designation()));
    }
    sources.sort(
        Comparator.comparing(Source::date)
            .thenComparing(s -> s.paymentId() != null)
            .thenComparing(s -> s.paymentId() == null ? 0L : s.paymentId()));

    List<Allocation> allocations = new ArrayList<>();
    Map<Long, Money> unallocated = new LinkedHashMap<>();
    for (Source source : sources) {
      Money remaining = source.amount();
      if (source.designation() != null) {
        for (Slot slot : slots) {
          if (slot.charge.type() == source.designation()) {
            remaining = apply(source, slot, remaining, allocations);
          }
        }
      }
      for (Slot slot : slots) {
        remaining = apply(source, slot, remaining, allocations);
      }
      if (source.paymentId() != null) {
        unallocated.put(source.paymentId(), remaining);
      }
    }

    Map<Long, Money> open = new HashMap<>();
    for (Slot slot : slots) {
      open.put(slot.charge.id(), slot.open);
    }
    for (ChargeRow charge : charges) {
      open.putIfAbsent(charge.id(), Money.ZERO);
    }
    return new Result(merge(allocations), unallocated, open, net);
  }

  /**
   * The allocation order from the system parameter value, e.g. {@code
   * "PREPAYMENT_OPERATING,...,BASE_RENT"}; types it doesn't name follow in the default order.
   * Unknown names make the whole value invalid, so the E-03 default applies.
   */
  static List<ChargeType> order(List<String> names) {
    List<ChargeType> order = new ArrayList<>();
    try {
      for (String name : names) {
        ChargeType type = ChargeType.valueOf(name.trim());
        if (!order.contains(type)) {
          order.add(type);
        }
      }
    } catch (IllegalArgumentException e) {
      return DEFAULT_ORDER;
    }
    for (ChargeType type : DEFAULT_ORDER) {
      if (!order.contains(type)) {
        order.add(type);
      }
    }
    return List.copyOf(order);
  }

  private static Money apply(
      Source source, Slot slot, Money remaining, List<Allocation> allocations) {
    if (!remaining.isPositive() || !slot.open.isPositive()) {
      return remaining;
    }
    Money take = min(remaining, slot.open);
    slot.open = slot.open.minus(take);
    if (source.paymentId() != null) {
      allocations.add(new Allocation(source.paymentId(), slot.charge.id(), take));
    }
    return remaining.minus(take);
  }

  /** One row per payment and charge. */
  private static List<Allocation> merge(List<Allocation> allocations) {
    Map<String, Allocation> merged = new LinkedHashMap<>();
    for (Allocation a : allocations) {
      merged.merge(
          a.paymentId() + "/" + a.chargeId(),
          a,
          (x, y) -> new Allocation(x.paymentId(), x.chargeId(), x.amount().plus(y.amount())));
    }
    return List.copyOf(merged.values());
  }

  private static int rank(List<ChargeType> order, ChargeType type) {
    int index = order.indexOf(type);
    return index >= 0 ? index : order.size() + type.ordinal();
  }

  private static Money min(Money a, Money b) {
    return a.isLessThan(b) ? a : b;
  }

  private static final class Slot {
    private final ChargeRow charge;
    private Money open;

    private Slot(ChargeRow charge) {
      this.charge = Objects.requireNonNull(charge);
      this.open = charge.amount();
    }
  }

  /**
   * A payment ({@code paymentId} set) or a credit from negative charges ({@code paymentId} null).
   */
  private record Source(Long paymentId, LocalDate date, Money amount, ChargeType designation) {}
}
