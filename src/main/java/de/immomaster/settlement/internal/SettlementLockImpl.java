package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The settlement lock (F-46, BR-08): a day of a property is locked if it lies in a RELEASED or
 * CLOSED settlement period of that property. Reopening by an administrator unlocks it again. Used
 * by costs, lease and ledger before every change.
 */
@Component
@Transactional(readOnly = true)
class SettlementLockImpl implements SettlementLock {

  private static final Set<SettlementStatus> LOCKED =
      EnumSet.of(SettlementStatus.RELEASED, SettlementStatus.CLOSED);

  private final SettlementPeriodRepository periods;

  SettlementLockImpl(SettlementPeriodRepository periods) {
    this.periods = periods;
  }

  @Override
  public boolean isLocked(long propertyId, LocalDate date) {
    Objects.requireNonNull(date, "date");
    return periods.existsCovering(propertyId, date, LOCKED);
  }

  @Override
  public boolean isLocked(long propertyId, DateRange range) {
    Objects.requireNonNull(range, "range");
    if (range.isOpen()) {
      return periods.existsFrom(propertyId, range.start(), LOCKED);
    }
    return periods.existsOverlapping(propertyId, range.start(), range.end(), LOCKED);
  }
}
