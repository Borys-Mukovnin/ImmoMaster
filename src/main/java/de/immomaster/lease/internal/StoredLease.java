package de.immomaster.lease.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.ConditionData;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeaseUnitData;
import de.immomaster.lease.RentComponentType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Turns a stored draft back into {@link LeaseData}, so activating it runs the same checks. */
final class StoredLease {

  private StoredLease() {}

  static LeaseData toData(Lease lease) {
    List<ConditionPeriod> periods = lease.getConditionPeriods();
    ConditionPeriod first = periods.isEmpty() ? null : periods.get(0);
    List<LeaseUnitData> units =
        lease.getLeaseUnits().stream()
            .map(
                u -> new LeaseUnitData(u.getRentalUnitId(), u.getShare(), additionalRent(first, u)))
            .toList();
    ConditionData conditions = null;
    if (first != null) {
      Money baseRent = null;
      Map<RentComponentType, Money> prepayments = new EnumMap<>(RentComponentType.class);
      for (RentComponent component : first.getRentComponents()) {
        if (component.getComponentType() == RentComponentType.BASE_RENT) {
          baseRent = component.getMonthlyAmount();
        } else if (component.getComponentType() != RentComponentType.ADDITIONAL_RENT) {
          prepayments.put(component.getComponentType(), component.getMonthlyAmount());
        }
      }
      conditions = new ConditionData(baseRent, prepayments, first.getHouseholdSize());
    }
    return new LeaseData(
        lease.getLeaseType(),
        lease.getStartDate(),
        lease.getEndDate(),
        lease.getNoticePeriodMonths(),
        lease.getParties().stream()
            .map(p -> new LeasePartyData(p.getPersonId(), p.getPartyRole()))
            .toList(),
        units,
        conditions,
        lease.getRemark());
  }

  private static Money additionalRent(ConditionPeriod period, LeaseUnit unit) {
    if (period == null) {
      return null;
    }
    return period.getRentComponents().stream()
        .filter(c -> c.getComponentType() == RentComponentType.ADDITIONAL_RENT)
        .filter(c -> c.getLeaseUnit() != null && c.getLeaseUnit().getId().equals(unit.getId()))
        .map(RentComponent::getMonthlyAmount)
        .findFirst()
        .orElse(null);
  }
}
