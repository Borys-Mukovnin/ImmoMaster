package de.immomaster.lease;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One condition period of an imported lease (F-83, {@code konditionen.csv}). It runs until the day
 * before the next period starts; the last one is open-ended.
 *
 * @param validFrom the first day
 * @param householdSize the number of persons in the household
 * @param baseRent the monthly base rent
 * @param additionalRent the monthly additional rent by rental unit ID; each unit must be part of
 *     the lease
 * @param prepayments the monthly prepayments by type ({@code PREPAYMENT_*} only)
 */
public record ConditionPeriodData(
    LocalDate validFrom,
    Integer householdSize,
    Money baseRent,
    Map<Long, Money> additionalRent,
    Map<RentComponentType, Money> prepayments) {

  /** Copies the maps and drops entries without an amount. */
  public ConditionPeriodData {
    Map<Long, Money> rents = new LinkedHashMap<>();
    if (additionalRent != null) {
      additionalRent.forEach((unit, amount) -> {
        if (unit != null && amount != null) {
          rents.put(unit, amount);
        }
      });
    }
    additionalRent = Collections.unmodifiableMap(rents);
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
