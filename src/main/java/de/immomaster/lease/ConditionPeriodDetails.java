package de.immomaster.lease;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/**
 * A condition period with its amounts and derived values (F-11), e.g. for the lease detail page.
 *
 * @param conditionPeriodId the condition period
 * @param valid its days; open-ended for the last period of an open-ended lease
 * @param changeReason why it was created; {@code null} for the first period of a lease
 * @param householdSize persons in the household
 * @param baseRent monthly base rent (Kaltmiete)
 * @param additionalRents monthly additional rent per lease unit ID
 * @param prepayments monthly prepayments per type
 * @param totalPrepayment sum of the prepayments (Vorauszahlung gesamt)
 * @param grossRent base rent + additional rents + prepayments (Warmmiete)
 * @param baseRentPerSquareMeter base rent per m² of living area of the lease's rental units in the
 *     period, rounded to cents; {@code null} without living area (e.g. a garage)
 */
public record ConditionPeriodDetails(
    long conditionPeriodId,
    DateRange valid,
    ConditionChangeReason changeReason,
    int householdSize,
    Money baseRent,
    Map<Long, Money> additionalRents,
    Map<RentComponentType, Money> prepayments,
    Money totalPrepayment,
    Money grossRent,
    BigDecimal baseRentPerSquareMeter) {

  public ConditionPeriodDetails {
    Objects.requireNonNull(valid, "valid");
    Objects.requireNonNull(baseRent, "baseRent");
    additionalRents = Map.copyOf(additionalRents);
    prepayments = Map.copyOf(prepayments);
    Objects.requireNonNull(totalPrepayment, "totalPrepayment");
    Objects.requireNonNull(grossRent, "grossRent");
  }
}
