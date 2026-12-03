package de.immomaster.lease;

import de.immomaster.common.Money;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * The first condition period of a new lease (Konditionen, F-10, F-11): it starts with the lease
 * (BR-04). Additional rent per unit is part of {@link LeaseUnitData}.
 *
 * @param baseRent monthly base rent (Kaltmiete)
 * @param prepayments monthly prepayments per type ({@code PREPAYMENT_*}); missing types = none
 * @param householdSize persons in the household (R-03)
 */
public record ConditionData(
    Money baseRent, Map<RentComponentType, Money> prepayments, Integer householdSize) {

  public ConditionData {
    // Types left empty in the form arrive as null values; they mean "no prepayment".
    Map<RentComponentType, Money> entered = new EnumMap<>(RentComponentType.class);
    if (prepayments != null) {
      prepayments.forEach((type, amount) -> {
        if (type != null && amount != null) {
          entered.put(type, amount);
        }
      });
    }
    prepayments = Collections.unmodifiableMap(entered);
  }
}
