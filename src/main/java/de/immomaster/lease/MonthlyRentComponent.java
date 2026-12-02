package de.immomaster.lease;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.util.Objects;

/**
 * One rent component (Mietbestandteil) of a lease as it applies within one month (F-11). If a
 * condition period changes within the month, the month has one entry per period, each with the days
 * it covers; the ledger prorates the monthly amount over those days (R-10).
 *
 * @param type the component type
 * @param monthlyAmount the full monthly amount of the condition period (not prorated)
 * @param leaseUnitId the lease unit an additional rent belongs to, {@code null} for components of
 *     the whole lease
 * @param validWithinMonth the days of the month this amount applies to (inside the lease term, the
 *     condition period and, for a lease-unit component, the lease unit's validity)
 */
public record MonthlyRentComponent(
    RentComponentType type, Money monthlyAmount, Long leaseUnitId, DateRange validWithinMonth) {

  public MonthlyRentComponent {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(monthlyAmount, "monthlyAmount");
    Objects.requireNonNull(validWithinMonth, "validWithinMonth");
    if (validWithinMonth.isOpen()) {
      throw new IllegalArgumentException("validWithinMonth must be closed");
    }
  }
}
