package de.immomaster.settlement;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Result overview of a calculated settlement period (F-44, UC-10 step 4, figure 6).
 *
 * @param periodId the period
 * @param tenantCostShare the allocatable costs borne by the tenants ("Umlagefähige Kosten", T-09)
 * @param prepaymentsPaid Σ prepayments paid of all parties ("Vorauszahlungen (IST)")
 * @param balance prepayments paid − tenant cost share ("Saldo gesamt"); positive is a credit
 * @param vacancyShare the landlord's share for vacancy, unrounded ("Leerstandsanteil")
 * @param roundingDifference Σ rounded party shares − tenant cost share (R-12), unrounded
 * @param maxLineDeviation the largest |Σ shares − amount| of a line (R-13 tolerance 0.001 €)
 * @param unitChecksPassed keys whose units of parties and vacancy add up to the total units
 * @param unitChecksTotal keys checked
 * @param shareChecksPassed cost items whose shares add up to the amount within the tolerance
 *     (T-12); the heating parts and the CO2 parts without a cost item count as one item each
 * @param shareChecksTotal cost items checked
 * @param problems German messages of everything that blocks the release (UC-10 4b)
 * @param parties the parties, by lease
 */
public record SettlementOverview(
    long periodId,
    Money tenantCostShare,
    Money prepaymentsPaid,
    Money balance,
    BigDecimal vacancyShare,
    BigDecimal roundingDifference,
    BigDecimal maxLineDeviation,
    int unitChecksPassed,
    int unitChecksTotal,
    int shareChecksPassed,
    int shareChecksTotal,
    List<String> problems,
    List<PartyResult> parties) {

  /** Checks for nulls and copies the lists. */
  public SettlementOverview {
    Objects.requireNonNull(tenantCostShare, "tenantCostShare");
    Objects.requireNonNull(prepaymentsPaid, "prepaymentsPaid");
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(vacancyShare, "vacancyShare");
    Objects.requireNonNull(roundingDifference, "roundingDifference");
    Objects.requireNonNull(maxLineDeviation, "maxLineDeviation");
    problems = List.copyOf(problems);
    parties = List.copyOf(parties);
  }
}
