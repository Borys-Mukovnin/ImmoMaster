package de.immomaster.lease.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import de.immomaster.common.DateRange;
import de.immomaster.lease.OccupancyConflict;
import de.immomaster.lease.OccupancyConflictException;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.UsageSegment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OccupancyCalculatorTest {

  private static final long EG_L = 1;
  private static final long GARAGE_L = 2;
  private static final Map<Long, String> CODES = Map.of(EG_L, "EG_L", GARAGE_L, "Garage_L");
  private static final BigDecimal FULL = BigDecimal.ONE;
  private static final BigDecimal HALF = new BigDecimal("0.5000");

  private static LocalDate d(int year, int month, int day) {
    return LocalDate.of(year, month, day);
  }

  private static OccupancyCalculator.Holding stored(
      long leaseId, String number, long unit, BigDecimal share, DateRange period) {
    return new OccupancyCalculator.Holding(
        leaseId, leaseId * 10, number, false, unit, share, period);
  }

  private static void check(List<OccupancyCalculator.Holding> stored, PlannedOccupancy... planned) {
    OccupancyCalculator.check(stored, List.of(planned), CODES::get);
  }

  @Test
  @DisplayName("F-16/UC-04 7a: an overlap is rejected with the hint to the conflicting lease")
  void overlapRejectedWithHint() {
    var existing = stored(14, "V-2025-014", EG_L, FULL, DateRange.from(d(2025, 8, 1)));

    var ex =
        catchThrowableOfType(
            OccupancyConflictException.class,
            () ->
                check(
                    List.of(existing),
                    new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 12, 1)))));

    assertThat(ex)
        .hasMessage(
            "Einheit EG_L ist vom 01.08.2025 bis unbefristet durch Vertrag V-2025-014 belegt.");
    assertThat(ex.conflicts())
        .containsExactly(
            new OccupancyConflict(
                EG_L, "EG_L", 14, "V-2025-014", false, DateRange.from(d(2025, 8, 1)), FULL));
  }

  @Test
  @DisplayName("T-15: a second full lease on Garage L in the same period is rejected")
  void t15SecondFullLeaseRejected() {
    var first = stored(1, "V-1", GARAGE_L, FULL, DateRange.ofYear(2025));

    assertThatThrownBy(() ->
            check(List.of(first), new PlannedOccupancy(GARAGE_L, FULL, DateRange.ofYear(2025))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessage("Einheit Garage_L ist vom 01.01.2025 bis 31.12.2025 durch Vertrag V-1 belegt.");
  }

  @Test
  @DisplayName("T-15: two leases à 0.5 on Garage L are accepted, a third 0.5 is rejected")
  void t15HalfShares() {
    var half1 = stored(1, "V-1", GARAGE_L, HALF, DateRange.from(d(2025, 1, 1)));
    assertThatCode(() ->
            check(
                List.of(half1),
                new PlannedOccupancy(GARAGE_L, HALF, DateRange.from(d(2025, 1, 1)))))
        .doesNotThrowAnyException();

    var half2 = stored(2, "V-2", GARAGE_L, HALF, DateRange.ofYear(2025));
    var ex =
        catchThrowableOfType(
            OccupancyConflictException.class,
            () ->
                check(
                    List.of(half1, half2),
                    new PlannedOccupancy(GARAGE_L, HALF, DateRange.ofYear(2025))));

    assertThat(ex)
        .hasMessage(
            "Einheit Garage_L ist vom 01.01.2025 bis unbefristet durch Vertrag V-1 (Anteil 0,5)"
                + " und vom 01.01.2025 bis 31.12.2025 durch Vertrag V-2 (Anteil 0,5) belegt.");
    assertThat(ex.conflicts())
        .extracting(OccupancyConflict::leaseNumber)
        .containsExactly("V-1", "V-2");
  }

  @Test
  @DisplayName("F-16: consecutive periods (end 31.05., next start 01.06.) are allowed")
  void consecutivePeriodsAllowed() {
    var before = stored(1, "V-1", EG_L, FULL, DateRange.of(d(2025, 1, 1), d(2025, 5, 31)));
    var after = stored(2, "V-2", EG_L, FULL, DateRange.from(d(2025, 7, 1)));

    assertThatCode(() ->
            check(
                List.of(before, after),
                new PlannedOccupancy(EG_L, FULL, DateRange.of(d(2025, 6, 1), d(2025, 6, 30)))))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("F-16: the check is day-exact; a single shared day is a conflict")
  void singleDayOverlap() {
    var before = stored(1, "V-1", EG_L, FULL, DateRange.of(d(2025, 1, 1), d(2025, 5, 31)));

    assertThatThrownBy(() ->
            check(
                List.of(before), new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 5, 31)))))
        .isInstanceOf(OccupancyConflictException.class);
  }

  @Test
  @DisplayName("F-16: an open-ended planned unit conflicts with a lease starting years later")
  void openEndedPlannedConflictsLater() {
    var future = stored(1, "V-1", EG_L, FULL, DateRange.of(d(2030, 1, 1), d(2030, 12, 31)));

    assertThatThrownBy(() ->
            check(List.of(future), new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 1, 1)))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessageContaining("vom 01.01.2030 bis 31.12.2030 durch Vertrag V-1");
  }

  @Test
  @DisplayName("F-16: other rental units and other periods do not conflict")
  void otherUnitsAndPeriodsIgnored() {
    var otherUnit = stored(1, "V-1", GARAGE_L, FULL, DateRange.from(d(2025, 1, 1)));
    var earlier = stored(2, "V-2", EG_L, FULL, DateRange.ofYear(2024));

    assertThatCode(() ->
            check(
                List.of(otherUnit, earlier),
                new PlannedOccupancy(EG_L, FULL, DateRange.from(d(2025, 1, 1)))))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("F-16: a draft reserves its unit and is named as Vertragsentwurf")
  void draftsCount() {
    var draft =
        new OccupancyCalculator.Holding(
            5L, 50L, "V-2025-020", true, EG_L, FULL, DateRange.from(d(2025, 1, 1)));

    var ex =
        catchThrowableOfType(
            OccupancyConflictException.class,
            () -> check(List.of(draft), new PlannedOccupancy(EG_L, FULL, DateRange.ofYear(2026))));

    assertThat(ex)
        .hasMessage(
            "Einheit EG_L ist vom 01.01.2025 bis unbefristet durch Vertragsentwurf V-2025-020"
                + " belegt.");
    assertThat(ex.conflicts()).extracting(OccupancyConflict::draft).containsExactly(true);
  }

  @Test
  @DisplayName("F-16: one lease holding the same unit twice above 1 is rejected")
  void planOverOccupiesByItself() {
    assertThatThrownBy(() ->
            check(
                List.of(),
                new PlannedOccupancy(EG_L, FULL, DateRange.ofYear(2025)),
                new PlannedOccupancy(EG_L, HALF, DateRange.from(d(2025, 12, 1)))))
        .isInstanceOf(OccupancyConflictException.class)
        .hasMessage(
            "Einheit EG_L ist in diesem Vertrag vom 01.12.2025 bis 31.12.2025 mehrfach mit"
                + " zusammen mehr als dem vollen Anteil belegt.")
        .extracting(e -> ((OccupancyConflictException) e).conflicts())
        .asInstanceOf(LIST)
        .isEmpty();
  }

  @Test
  @DisplayName("F-16: conflicts on several units are all reported")
  void severalUnits() {
    var flat = stored(1, "V-1", EG_L, FULL, DateRange.from(d(2025, 1, 1)));
    var garage = stored(2, "V-2", GARAGE_L, FULL, DateRange.from(d(2025, 1, 1)));

    var ex =
        catchThrowableOfType(
            OccupancyConflictException.class,
            () ->
                check(
                    List.of(flat, garage),
                    new PlannedOccupancy(EG_L, FULL, DateRange.ofYear(2025)),
                    new PlannedOccupancy(GARAGE_L, FULL, DateRange.ofYear(2025))));

    assertThat(ex.conflicts())
        .extracting(OccupancyConflict::unitCode)
        .containsExactly("EG_L", "Garage_L");
    assertThat(ex.getMessage()).contains("Einheit EG_L ist", "Einheit Garage_L ist");
  }

  @Test
  @DisplayName(
      "E-10/T-16: days without a lease unit form a vacant segment (01.03.–31.05. = 92 days)")
  void vacancySegments() {
    var before = stored(1, "V-1", EG_L, FULL, DateRange.of(d(2025, 1, 1), d(2025, 2, 28)));
    var after = stored(2, "V-2", EG_L, FULL, DateRange.from(d(2025, 6, 1)));

    List<UsageSegment> segments =
        OccupancyCalculator.usageSegments(
            List.of(EG_L), List.of(after, before), DateRange.ofYear(2025));

    assertThat(segments)
        .extracting(UsageSegment::period, UsageSegment::isVacant)
        .containsExactly(
            tuple(DateRange.of(d(2025, 1, 1), d(2025, 2, 28)), false),
            tuple(DateRange.of(d(2025, 3, 1), d(2025, 5, 31)), true),
            tuple(DateRange.of(d(2025, 6, 1), d(2025, 12, 31)), false));
    assertThat(segments.get(1).period().days()).isEqualTo(92);
    assertThat(segments.get(1).vacantShare()).isEqualByComparingTo("1");
    assertThat(segments.get(2).occupants()).containsExactly(new UsageSegment.Occupant(2, 20, FULL));
  }

  @Test
  @DisplayName("E-10: shared units split into segments with occupied and vacant share")
  void partialShareSegments() {
    var half1 = stored(1, "V-1", GARAGE_L, HALF, DateRange.from(d(2025, 1, 1)));
    var half2 = stored(2, "V-2", GARAGE_L, HALF, DateRange.of(d(2025, 4, 1), d(2025, 9, 30)));

    List<UsageSegment> segments =
        OccupancyCalculator.usageSegments(
            List.of(GARAGE_L, EG_L), List.of(half1, half2), DateRange.ofYear(2025));

    assertThat(segments)
        .extracting(UsageSegment::rentalUnitId, UsageSegment::period)
        .containsExactly(
            tuple(GARAGE_L, DateRange.of(d(2025, 1, 1), d(2025, 3, 31))),
            tuple(GARAGE_L, DateRange.of(d(2025, 4, 1), d(2025, 9, 30))),
            tuple(GARAGE_L, DateRange.of(d(2025, 10, 1), d(2025, 12, 31))),
            tuple(EG_L, DateRange.ofYear(2025)));
    assertThat(segments.get(0).vacantShare()).isEqualByComparingTo("0.5");
    assertThat(segments.get(1).vacantShare()).isEqualByComparingTo("0");
    assertThat(segments.get(2).vacantShare()).isEqualByComparingTo("0.5");
    assertThat(segments.get(3).vacantShare()).isEqualByComparingTo("1");
    assertThat(segments.get(1).occupants())
        .extracting(UsageSegment.Occupant::leaseId)
        .containsExactly(1L, 2L);
  }

  @Test
  @DisplayName("E-10: an open-ended period ends with an open-ended segment")
  void openEndedPeriod() {
    var lease = stored(1, "V-1", EG_L, FULL, DateRange.of(d(2025, 1, 1), d(2025, 6, 30)));

    assertThat(
            OccupancyCalculator.usageSegments(
                List.of(EG_L), List.of(lease), DateRange.from(d(2025, 1, 1))))
        .extracting(UsageSegment::period, UsageSegment::isVacant)
        .containsExactly(
            tuple(DateRange.of(d(2025, 1, 1), d(2025, 6, 30)), false),
            tuple(DateRange.from(d(2025, 7, 1)), true));
  }
}
