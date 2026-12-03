package de.immomaster.lease;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * The conditions of a lease from a day on (F-11, UC-05). It holds the complete new values, not only
 * the changed ones: the form shows the values in force on {@code validFrom}, the user changes some
 * of them.
 *
 * @param validFrom first day of the new values („gültig ab“)
 * @param reason the reason of the change
 * @param baseRent monthly base rent (Kaltmiete)
 * @param additionalRents monthly additional rent per lease unit ID; missing units = none
 * @param prepayments monthly prepayments per type ({@code PREPAYMENT_*}); missing types = none
 * @param householdSize persons in the household (R-03)
 */
public record ConditionChangeData(
    LocalDate validFrom,
    ConditionChangeReason reason,
    Money baseRent,
    Map<Long, Money> additionalRents,
    Map<RentComponentType, Money> prepayments,
    Integer householdSize) {

  public ConditionChangeData {
    // Fields left empty in the form arrive as null values; they mean "none".
    Map<Long, Money> rents = new HashMap<>();
    if (additionalRents != null) {
      additionalRents.forEach((unit, amount) -> {
        if (unit != null && amount != null) {
          rents.put(unit, amount);
        }
      });
    }
    additionalRents = Collections.unmodifiableMap(rents);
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
