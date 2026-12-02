package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WorkingDaysTest {

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({
    "2026-01, 2026-01-06", // 01.01. holiday, 02.01. Fri, 05.01. Mon, 06.01. Tue (decision file)
    "2025-05, 2025-05-06", // 01.05. holiday (Thu), 02.05. Fri, 05.05. Mon, 06.05. Tue
    "2025-10, 2025-10-06", // 01.10. Wed, 02.10. Thu, 03.10. holiday (Fri), 06.10. Mon
    "2025-03, 2025-03-05", // 01./02.03. weekend (Saturday is no working day)
    "2025-12, 2025-12-03",
    "2026-04, 2026-04-07", // 01., 02.04.; 03.04. Good Friday, 06.04. Easter Monday; 07.04.
    "2024-04, 2024-04-04" // 01.04. Easter Monday 2024; 02., 03., 04.04.
  })
  @DisplayName("F-20: due date is the 3rd working day (Mon–Fri, no nationwide holidays)")
  void thirdWorkingDay(String month, String expected) {
    assertThat(WorkingDays.nthWorkingDay(YearMonth.parse(month), 3))
        .isEqualTo(LocalDate.parse(expected));
  }

  @Test
  @DisplayName("F-20: Easter-based holidays (Good Friday, Easter Monday, Ascension, Whit Monday)")
  void movableHolidays() {
    assertThat(WorkingDays.easterSunday(2024)).isEqualTo(LocalDate.of(2024, 3, 31));
    assertThat(WorkingDays.easterSunday(2025)).isEqualTo(LocalDate.of(2025, 4, 20));
    assertThat(WorkingDays.easterSunday(2026)).isEqualTo(LocalDate.of(2026, 4, 5));
    assertThat(WorkingDays.isPublicHoliday(LocalDate.of(2026, 4, 3))).isTrue();
    assertThat(WorkingDays.isPublicHoliday(LocalDate.of(2026, 4, 6))).isTrue();
    assertThat(WorkingDays.isPublicHoliday(LocalDate.of(2026, 5, 14))).isTrue();
    assertThat(WorkingDays.isPublicHoliday(LocalDate.of(2026, 5, 25))).isTrue();
    assertThat(WorkingDays.isPublicHoliday(LocalDate.of(2026, 12, 24))).isFalse();
    assertThat(WorkingDays.isWorkingDay(LocalDate.of(2026, 1, 3))).as("Saturday").isFalse();
    assertThatThrownBy(() -> WorkingDays.nthWorkingDay(YearMonth.of(2026, 1), 0))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
