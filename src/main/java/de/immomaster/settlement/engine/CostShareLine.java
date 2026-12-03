package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * One allocated cost line: a cost item, or a part of the heating or CO2 costs, split over the
 * parties and the vacancy (R-06). All amounts are unrounded (R-12).
 *
 * @param kind what the line stands for
 * @param costItemId the cost item for {@link CostShareKind#COST_ITEM}, otherwise null
 * @param name the cost item's name, or the cost type of the heating/CO2 part
 * @param method the allocation method of the key
 * @param keyCode the allocation key code
 * @param amount the allocation amount (Umlagebetrag)
 * @param totalUnits G_k
 * @param partyShares the share of every party with units in this line, ordered by lease ID
 * @param vacancyUnits the key units of the vacancy
 * @param vacancyShare the vacancy's share (landlord's part)
 */
public record CostShareLine(
    CostShareKind kind,
    Long costItemId,
    String name,
    AllocationMethod method,
    String keyCode,
    Money amount,
    BigDecimal totalUnits,
    List<PartyCostShare> partyShares,
    BigDecimal vacancyUnits,
    Money vacancyShare) {

  /** Control-total tolerance per cost line (R-13). */
  public static final Money TOLERANCE = Money.of("0.001");

  /** Checks for nulls and copies the list. */
  public CostShareLine {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(totalUnits, "totalUnits");
    partyShares = List.copyOf(Objects.requireNonNull(partyShares, "partyShares"));
    Objects.requireNonNull(vacancyUnits, "vacancyUnits");
    Objects.requireNonNull(vacancyShare, "vacancyShare");
  }

  /**
   * Returns the share of a party.
   *
   * @param leaseId the lease
   * @return its share, 0 € if the party has no share in this line
   */
  public Money shareOf(long leaseId) {
    return partyShares.stream()
        .filter(s -> s.leaseId() == leaseId)
        .map(PartyCostShare::share)
        .findFirst()
        .orElse(Money.ZERO);
  }

  /**
   * Σ shares of all parties and the vacancy.
   *
   * @return the unrounded sum
   */
  public Money sharesTotal() {
    return Money.sum(partyShares.stream().map(PartyCostShare::share).toList()).plus(vacancyShare);
  }

  /**
   * Σ units of all parties and the vacancy.
   *
   * @return the unrounded sum
   */
  public BigDecimal unitsTotal() {
    return partyShares.stream().map(PartyCostShare::units).reduce(vacancyUnits, BigDecimal::add);
  }

  /**
   * Whether the line passes both control totals (R-13): Σ units = G_k and |Σ shares incl. vacancy −
   * amount| ≤ 0.001 €.
   *
   * <p>For lines built by the engine Σ units = G_k always holds, because both sums run over the
   * same segments (R-05); that half guards lines built elsewhere. The share check is the real one.
   *
   * @return true if both hold
   */
  public boolean controlTotalsMatch() {
    return unitsTotal().compareTo(totalUnits) == 0
        && !sharesTotal().minus(amount).abs().isGreaterThan(TOLERANCE);
  }
}
