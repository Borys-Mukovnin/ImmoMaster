package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Totals of a settlement period (Gesamtabrechnung, e.g. T-09).
 *
 * @param allocatedCosts Σ allocation amounts of all lines (parties and vacancy), unrounded
 * @param tenantCostShare Σ unrounded cost shares of all parties, rounded to cents (R-12): the
 *     allocatable costs borne by the tenants ("Umlagefähige Kosten" of T-09). It can differ from
 *     the sum of the parties' rounded cost shares by {@code roundingDifference}
 * @param vacancyShare the vacancy's share of all lines (landlord), unrounded
 * @param co2LandlordShare the landlord's part of the CO2 costs (R-09), unrounded
 * @param prepaymentsPaid Σ VZ_IST of all parties
 * @param prepaymentsDue Σ VZ_SOLL of all parties (informative)
 * @param balance prepayments paid − tenant cost share
 * @param roundingDifference Σ of the parties' rounded cost shares − tenant cost share; shown so the
 *     parties' balances can be reconciled with the total (R-12)
 * @param vacancyRate Σ (area × vacancy days) / Σ (area × Tage_P) (R-15), 10 decimal places; 0 if
 *     the units have no area
 */
public record SettlementTotals(
    Money allocatedCosts,
    Money tenantCostShare,
    Money vacancyShare,
    Money co2LandlordShare,
    Money prepaymentsPaid,
    Money prepaymentsDue,
    Money balance,
    Money roundingDifference,
    BigDecimal vacancyRate) {

  /** Checks for nulls. */
  public SettlementTotals {
    Objects.requireNonNull(allocatedCosts, "allocatedCosts");
    Objects.requireNonNull(tenantCostShare, "tenantCostShare");
    Objects.requireNonNull(vacancyShare, "vacancyShare");
    Objects.requireNonNull(co2LandlordShare, "co2LandlordShare");
    Objects.requireNonNull(prepaymentsPaid, "prepaymentsPaid");
    Objects.requireNonNull(prepaymentsDue, "prepaymentsDue");
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(roundingDifference, "roundingDifference");
    Objects.requireNonNull(vacancyRate, "vacancyRate");
  }
}
