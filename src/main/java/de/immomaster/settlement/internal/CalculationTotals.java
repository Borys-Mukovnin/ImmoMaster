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
    BigDecimal maxDeviation = BigDecimal.ZERO;
    int sharesPassed = 0;
    for (CostShareLine line : lines) {
      boolean unitsMatch = line.unitsTotal().compareTo(line.totalUnits()) == 0;
      keys.merge(
          line.keyCode() == null ? line.method().name() : line.keyCode(),
          unitsMatch,
          Boolean::logicalAnd);
      Money deviation = line.sharesTotal().minus(line.amount()).abs();
      maxDeviation = maxDeviation.max(deviation.amount());
      if (!deviation.isGreaterThan(CostShareLine.TOLERANCE)) {
        sharesPassed++;
      }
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
    result.shareChecksPassed = sharesPassed;
    result.shareChecksTotal = lines.size();
    String joined = String.join(PROBLEM_SEPARATOR, problems);
    result.controlProblems = joined.length() > 4000 ? joined.substring(0, 3999) + "…" : joined;
    return result;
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
