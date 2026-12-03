package de.immomaster.settlement.internal;

import de.immomaster.common.Money;
import de.immomaster.settlement.engine.CostShareLine;
import de.immomaster.settlement.engine.SettlementCalculation;
import de.immomaster.settlement.engine.SettlementTotals;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Totals and control totals (R-13) of the current calculation of a period, for the result overview
 * (F-44, UC-10 step 4, figure 6). Stored with the run because the engine's totals and the per-line
 * checks are not derivable from the party settlements alone (the vacancy has none).
 */
@Embeddable
public class CalculationTotals {

  /** Separates the stored problem messages. */
  static final String PROBLEM_SEPARATOR = "\n";

  @Column(name = "tenant_cost_share", precision = 14, scale = 2)
  private Money tenantCostShare;

  @Column(name = "vacancy_share", precision = 24, scale = 10)
  private BigDecimal vacancyShare;

  @Column(name = "prepayments_paid", precision = 14, scale = 2)
  private Money prepaymentsPaid;

  @Column(name = "balance_total", precision = 14, scale = 2)
  private Money balance;

  @Column(name = "rounding_difference", precision = 24, scale = 10)
  private BigDecimal roundingDifference;

  @Column(name = "max_line_deviation", precision = 24, scale = 10)
  private BigDecimal maxLineDeviation;

  @Column(name = "unit_checks_passed")
  private Integer unitChecksPassed;

  @Column(name = "unit_checks_total")
  private Integer unitChecksTotal;

  @Column(name = "share_checks_passed")
  private Integer shareChecksPassed;

  @Column(name = "share_checks_total")
  private Integer shareChecksTotal;

  @Column(name = "control_problems", length = 4000)
  private String controlProblems;

  protected CalculationTotals() {}

  /**
   * Takes the totals and evaluates the control totals of a calculation: per key, Σ units of parties
   * and vacancy = total units; per line, Σ shares = amount within {@link CostShareLine#TOLERANCE}.
   */
  static CalculationTotals of(SettlementCalculation calculation, List<String> problems) {
    SettlementTotals totals = calculation.totals();
    List<CostShareLine> lines = calculation.allocation().lines();
    Map<String, Boolean> keys = new LinkedHashMap<>();
    Map<String, Boolean> costItems = new LinkedHashMap<>();
    BigDecimal maxDeviation = BigDecimal.ZERO;
    for (CostShareLine line : lines) {
      boolean unitsMatch = line.unitsTotal().compareTo(line.totalUnits()) == 0;
      keys.merge(
          line.keyCode() == null ? line.method().name() : line.keyCode(),
          unitsMatch,
          Boolean::logicalAnd);
      Money deviation = line.sharesTotal().minus(line.amount()).abs();
      maxDeviation = maxDeviation.max(deviation.amount());
      // T-12 / R-13 check per cost item; heating and CO2 parts without an item count as one each
      costItems.merge(
          costItemGroup(line),
          !deviation.isGreaterThan(CostShareLine.TOLERANCE),
          Boolean::logicalAnd);
    }
    CalculationTotals result = new CalculationTotals();
    result.tenantCostShare = totals.tenantCostShare();
    result.vacancyShare = totals.vacancyShare().amount();
    result.prepaymentsPaid = totals.prepaymentsPaid();
    result.balance = totals.balance();
    result.roundingDifference = totals.roundingDifference().amount();
    result.maxLineDeviation = maxDeviation;
    result.unitChecksPassed = (int) keys.values().stream().filter(Boolean::booleanValue).count();
    result.unitChecksTotal = keys.size();
    result.shareChecksPassed =
        (int) costItems.values().stream().filter(Boolean::booleanValue).count();
    result.shareChecksTotal = costItems.size();
    result.controlProblems = joinWhole(problems);
    return result;
  }

  private static String costItemGroup(CostShareLine line) {
    if (line.costItemId() != null) {
      return "item:" + line.costItemId();
    }
    return switch (line.kind()) {
      case HEATING_BASE, HEATING_CONSUMPTION -> "heating";
      case CO2_BASE, CO2_CONSUMPTION -> "co2";
      case COST_ITEM -> "item:" + line.name();
    };
  }

  /** Joins whole messages up to the column length; the rest is summarised, never cut mid-way. */
  private static String joinWhole(List<String> problems) {
    StringBuilder joined = new StringBuilder();
    for (int i = 0; i < problems.size(); i++) {
      String next = (joined.isEmpty() ? "" : PROBLEM_SEPARATOR) + problems.get(i);
      String rest = PROBLEM_SEPARATOR + "… und " + (problems.size() - i) + " weitere Probleme.";
      if (joined.length() + next.length() + rest.length() > 4000) {
        return joined + rest;
      }
      joined.append(next);
    }
    return joined.toString();
  }

  public Money getTenantCostShare() {
    return tenantCostShare;
  }

  public BigDecimal getVacancyShare() {
    return vacancyShare;
  }

  public Money getPrepaymentsPaid() {
    return prepaymentsPaid;
  }

  public Money getBalance() {
    return balance;
  }

  public BigDecimal getRoundingDifference() {
    return roundingDifference;
  }

  public BigDecimal getMaxLineDeviation() {
    return maxLineDeviation;
  }

  public int getUnitChecksPassed() {
    return unitChecksPassed;
  }

  public int getUnitChecksTotal() {
    return unitChecksTotal;
  }

  public int getShareChecksPassed() {
    return shareChecksPassed;
  }

  public int getShareChecksTotal() {
    return shareChecksTotal;
  }

  /** The problems that block the release (UC-10 4b), empty if there are none. */
  public List<String> getControlProblems() {
    return controlProblems == null || controlProblems.isEmpty()
        ? List.of()
        : List.of(controlProblems.split(PROBLEM_SEPARATOR));
  }
}
