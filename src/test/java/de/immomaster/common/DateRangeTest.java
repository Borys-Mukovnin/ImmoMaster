package de.immomaster.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DateRangeTest {

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  @Test
  @DisplayName("validates start and end")
  void validates() {
    assertThatThrownBy(() -> new DateRange(null, d("2025-01-01")))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> DateRange.of(d("2025-01-02"), d("2025-01-01")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> DateRange.of(d("2025-01-01"), null))
        .isInstanceOf(NullPointerException.class);
    assertThat(DateRange.of(d("2025-01-01"), d("2025-01-01")).days()).isEqualTo(1);
  }

  @Test
  @DisplayName("R-01: days include both ends; 365 or 366 per calendar year")
  void daysPerYear() {
    assertThat(DateRange.ofYear(2025).days()).isEqualTo(365);
    assertThat(DateRange.ofYear(2024).days()).isEqualTo(366);
    assertThat(DateRange.ofYear(2025).start()).isEqualTo(d("2025-01-01"));
    assertThat(DateRange.ofYear(2025).end()).isEqualTo(d("2025-12-31"));
    assertThat(DateRange.ofMonth(YearMonth.of(2024, 2)).days()).isEqualTo(29);
  }

  @Test
  @DisplayName("open-ended ranges contain all later days but have no length")
  void openEnded() {
    DateRange open = DateRange.from(d("2025-03-01"));
    assertThat(open.isOpen()).isTrue();
    assertThat(open.contains(d("2099-12-31"))).isTrue();
    assertThat(open.contains(d("2025-02-28"))).isFalse();
    assertThatThrownBy(open::days).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(open::splitByMonth).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(open::splitByYear).isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("contains is inclusive at both ends")
  void containsInclusive() {
    DateRange r = DateRange.of(d("2025-01-10"), d("2025-01-20"));
    assertThat(r.isOpen()).isFalse();
    assertThat(r.contains(d("2025-01-10"))).isTrue();
    assertThat(r.contains(d("2025-01-20"))).isTrue();
    assertThat(r.contains(d("2025-01-09"))).isFalse();
    assertThat(r.contains(d("2025-01-21"))).isFalse();
  }

  @Test
  @DisplayName("F-16: ranges sharing a single day overlap, adjacent ranges do not")
  void overlaps() {
    DateRange jan = DateRange.of(d("2025-01-01"), d("2025-01-31"));
    assertThat(jan.overlaps(DateRange.of(d("2025-01-31"), d("2025-02-28")))).isTrue();
    assertThat(jan.overlaps(DateRange.of(d("2025-02-01"), d("2025-02-28")))).isFalse();
    assertThat(jan.overlaps(DateRange.from(d("2024-06-01")))).isTrue();
    assertThat(DateRange.from(d("2025-02-01")).overlaps(jan)).isFalse();
    assertThat(DateRange.from(d("2025-02-01")).overlaps(DateRange.from(d("2030-01-01")))).isTrue();
  }

  @Test
  @DisplayName("intersection returns the common days")
  void intersection() {
    DateRange year = DateRange.ofYear(2025);
    assertThat(year.intersection(DateRange.of(d("2024-11-01"), d("2025-02-15"))))
        .contains(DateRange.of(d("2025-01-01"), d("2025-02-15")));
    assertThat(year.intersection(DateRange.from(d("2025-07-01"))))
        .contains(DateRange.of(d("2025-07-01"), d("2025-12-31")));
    assertThat(DateRange.from(d("2025-07-01")).intersection(year))
        .contains(DateRange.of(d("2025-07-01"), d("2025-12-31")));
    assertThat(DateRange.from(d("2025-07-01")).intersection(DateRange.from(d("2026-01-01"))))
        .contains(DateRange.from(d("2026-01-01")));
    assertThat(year.intersection(DateRange.ofYear(2026))).isEmpty();
  }

  @Test
  @DisplayName("R-10: splits into calendar months with partial first and last month")
  void splitByMonth() {
    DateRange r = DateRange.of(d("2025-01-17"), d("2025-03-05"));
    assertThat(r.splitByMonth())
        .containsExactly(
            DateRange.of(d("2025-01-17"), d("2025-01-31")),
            DateRange.of(d("2025-02-01"), d("2025-02-28")),
            DateRange.of(d("2025-03-01"), d("2025-03-05")));
    assertThat(r.splitByMonth().get(0).days()).isEqualTo(15);
    assertThat(DateRange.ofYear(2025).splitByMonth()).hasSize(12);
    assertThat(DateRange.of(d("2025-05-03"), d("2025-05-03")).splitByMonth())
        .containsExactly(DateRange.of(d("2025-05-03"), d("2025-05-03")));
  }

  @Test
  @DisplayName("R-10: month split crosses the year boundary and leap-year February")
  void splitByMonthAcrossYearAndLeapYear() {
    assertThat(DateRange.of(d("2024-12-20"), d("2025-01-10")).splitByMonth())
        .containsExactly(
            DateRange.of(d("2024-12-20"), d("2024-12-31")),
            DateRange.of(d("2025-01-01"), d("2025-01-10")));
    assertThat(DateRange.of(d("2024-02-15"), d("2024-03-01")).splitByMonth())
        .extracting(DateRange::days)
        .containsExactly(15L, 1L);
  }

  @Test
  @DisplayName("splits into calendar years")
  void splitByYear() {
    DateRange r = DateRange.of(d("2023-10-01"), d("2025-03-31"));
    assertThat(r.splitByYear())
        .containsExactly(
            DateRange.of(d("2023-10-01"), d("2023-12-31")),
            DateRange.ofYear(2024),
            DateRange.of(d("2025-01-01"), d("2025-03-31")));
    assertThat(DateRange.ofYear(2025).splitByYear()).containsExactly(DateRange.ofYear(2025));
  }
}
