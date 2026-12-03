package de.immomaster.common.time;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PublicHolidaysTest {

  @ParameterizedTest(name = "{0}")
  @CsvSource({"2024, 2024-03-31", "2025, 2025-04-20", "2026, 2026-04-05", "2027, 2027-03-28"})
  @DisplayName("Easter Sunday (Meeus/Jones/Butcher)")
  void easterSunday(int year, String expected) {
    assertThat(PublicHolidays.easterSunday(year)).isEqualTo(LocalDate.parse(expected));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "2026-01-01", // Neujahr
    "2026-04-03", // Karfreitag
    "2026-04-06", // Ostermontag
    "2026-05-01", // Tag der Arbeit
    "2026-05-14", // Christi Himmelfahrt
    "2026-05-25", // Pfingstmontag
    "2026-10-03", // Tag der Deutschen Einheit
    "2026-12-25",
    "2026-12-26",
    "2027-03-29" // Ostermontag 2027
  })
  @DisplayName("nationwide holidays, fixed and Easter-based")
  void holidays(String date) {
    assertThat(PublicHolidays.isNationwideHoliday(LocalDate.parse(date))).isTrue();
  }

  @Test
  @DisplayName("ordinary days and state-only holidays are no nationwide holidays")
  void noHolidays() {
    assertThat(PublicHolidays.isNationwideHoliday(LocalDate.of(2026, 12, 24))).isFalse();
    assertThat(PublicHolidays.isNationwideHoliday(LocalDate.of(2026, 1, 6)))
        .as("Hl. Drei Könige")
        .isFalse();
    assertThat(PublicHolidays.isNationwideHoliday(LocalDate.of(2026, 4, 5)))
        .as("Easter Sunday")
        .isFalse();
  }
}
