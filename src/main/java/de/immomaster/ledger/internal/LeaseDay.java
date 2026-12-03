package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseSummary;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Which parties and units a ledger page shows for a lease at a reference date (F-23). */
final class LeaseDay {

  private LeaseDay() {}

  /** The reference date, or the lease's last day if it ended before, or its first day. */
  static LocalDate within(LeaseSummary lease, LocalDate referenceDate) {
    if (lease.endDate() != null && lease.endDate().isBefore(referenceDate)) {
      return lease.endDate();
    }
    return referenceDate.isBefore(lease.startDate()) ? lease.startDate() : referenceDate;
  }

  /** The entries valid on the day, or the last ones before it. */
  static <T> List<T> validOrLast(List<T> all, Function<T, DateRange> validity, LocalDate day) {
    List<T> valid = all.stream().filter(e -> validity.apply(e).contains(day)).toList();
    if (!valid.isEmpty()) {
      return valid;
    }
    LocalDate lastEnd =
        all.stream()
            .map(e -> validity.apply(e).end())
            .filter(Objects::nonNull)
            .max(LocalDate::compareTo)
            .orElse(null);
    return all.stream().filter(e -> Objects.equals(validity.apply(e).end(), lastEnd)).toList();
  }

  /** Person IDs of the parties on the day (or the last ones), main tenant first. */
  static List<Long> personIds(List<LeasePartySummary> parties, LocalDate day) {
    return validOrLast(parties, LeasePartySummary::validity, day).stream()
        .sorted(Comparator.comparing(LeasePartySummary::role))
        .map(LeasePartySummary::personId)
        .toList();
  }
}
