package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One cost line as a party sees it in the result overview (figure 6) and the letter's allocation
 * table (F-45): the line's amount and key, the party's units and its share. Unrounded (R-12).
 *
 * @param kind what the line stands for
 * @param costItemId the cost item for {@link CostShareKind#COST_ITEM}, otherwise null
 * @param name the cost item's name, or the heating/CO2 part
 * @param keyCode the allocation key code
 * @param amount the line's allocation amount (Umlagebetrag)
 * @param totalUnits G_k
 * @param units the party's units E
 * @param share the party's share
 */
public record PartyCostLine(
    CostShareKind kind,
    Long costItemId,
    String name,
    String keyCode,
    Money amount,
    BigDecimal totalUnits,
    BigDecimal units,
    Money share) {

  /** Checks for nulls. */
  public PartyCostLine {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(keyCode, "keyCode");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(totalUnits, "totalUnits");
    Objects.requireNonNull(units, "units");
    Objects.requireNonNull(share, "share");
  }
}
