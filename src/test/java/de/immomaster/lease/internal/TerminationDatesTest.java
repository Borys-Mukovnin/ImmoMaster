package de.immomaster.lease.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.lease.LeaseType;
import de.immomaster.lease.TerminatingParty;
import de.immomaster.lease.TerminationProposal;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TerminationDatesTest {

  private static final LocalDate RECENT_START = LocalDate.of(2025, 1, 1);

  private static LocalDate tenantEnd(String receivedOn) {
    return TerminationDates.propose(
            RECENT_START,
            LeaseType.RESIDENTIAL,
            LocalDate.parse(receivedOn),
            TerminatingParty.TENANT)
        .endDate();
  }

  @Test
  @DisplayName(
      "F-13: received Mon 05.04.2027 is after the 3rd working day (Sat 03.04.) -> 31.07.2027")
  void decisionExample() {
    TerminationProposal proposal =
        TerminationDates.propose(
            RECENT_START, LeaseType.RESIDENTIAL, LocalDate.of(2027, 4, 5), TerminatingParty.TENANT);

    assertThat(proposal.thirdWorkingDay()).isEqualTo(LocalDate.of(2027, 4, 3));
    assertThat(proposal.endDate()).isEqualTo(LocalDate.of(2027, 7, 31));
    assertThat(proposal.extensionMonths()).isZero();
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({
    "2026-03, 2026-03-04", // Mon 02., Tue 03., Wed 04. (Sunday 01. does not count)
    "2027-04, 2027-04-03", // Thu 01., Fri 02., Sat 03.: Saturday counts
    "2026-01, 2026-01-05", // 01.01. holiday, Fri 02., Sat 03., Sun 04. skipped, Mon 05.
    "2026-04, 2026-04-04", // Wed 01., Thu 02., Fri 03. Good Friday, Sat 04.
    "2026-10, 2026-10-05", // Thu 01., Fri 02., Sat 03. holiday, Sun 04., Mon 05.
    "2024-04, 2024-04-04" // Mon 01. Easter Monday, Tue 02., Wed 03., Thu 04.
  })
  @DisplayName("F-13: 3rd working day counts Mon–Sat without Sundays and nationwide holidays")
  void thirdWorkingDay(String month, String expected) {
    assertThat(TerminationDates.thirdWorkingDay(YearMonth.parse(month)))
        .isEqualTo(LocalDate.parse(expected));
  }

  @ParameterizedTest(name = "received {0} -> ends {1}")
  @CsvSource({
    "2026-03-04, 2026-05-31", // on the 3rd working day: in time
    "2026-03-05, 2026-06-30", // one day later: one month more
    "2026-01-05, 2026-03-31", // after holiday, Saturday and Sunday still in time
    "2026-01-06, 2026-04-30",
    "2027-12-03, 2028-02-29", // month-end of a leap February
    "2026-12-02, 2027-02-28", // month-end of February
    "2026-11-30, 2027-02-28", // last day of a month is late
    "2026-07-01, 2026-09-30" // first day of a month is in time
  })
  @DisplayName(
      "F-13: received by the 3rd working day -> end of the month after next, else one later")
  void tenantNotice(String receivedOn, String expected) {
    assertThat(tenantEnd(receivedOn)).isEqualTo(LocalDate.parse(expected));
  }

  @ParameterizedTest(name = "start {0}, received {1} -> +{2} months, ends {3}")
  @CsvSource({
    "2021-03-03, 2026-03-02, 0, 2026-05-31", // one day short of 5 years
    "2021-03-02, 2026-03-02, 3, 2026-08-31", // exactly 5 years
    "2018-03-03, 2026-03-02, 3, 2026-08-31", // one day short of 8 years
    "2018-03-02, 2026-03-02, 6, 2026-11-30", // exactly 8 years
    "2001-01-01, 2026-03-02, 6, 2026-11-30", // no further extension after 8 years
    "2020-02-29, 2025-02-28, 0, 2025-05-31", // start on 29.02.: 28.02. five years later is short
    "2020-02-29, 2025-03-01, 3, 2025-08-31" // 01.03. counts as 5 years
  })
  @DisplayName("F-13: landlord's notice is extended by 3 months after 5 and 6 months after 8 years")
  void landlordExtension(String start, String receivedOn, int months, String expected) {
    TerminationProposal proposal =
        TerminationDates.propose(
            LocalDate.parse(start),
            LeaseType.RESIDENTIAL,
            LocalDate.parse(receivedOn),
            TerminatingParty.LANDLORD);

    assertThat(proposal.extensionMonths()).isEqualTo(months);
    assertThat(proposal.endDate()).isEqualTo(LocalDate.parse(expected));
  }

  @Test
  @DisplayName("F-13: no extension for the tenant or for a garage lease")
  void noExtension() {
    LocalDate start = LocalDate.of(2001, 1, 1);
    LocalDate receivedOn = LocalDate.of(2026, 3, 2);

    assertThat(
            TerminationDates.propose(
                    start, LeaseType.RESIDENTIAL, receivedOn, TerminatingParty.TENANT)
                .endDate())
        .isEqualTo(LocalDate.of(2026, 5, 31));
    assertThat(
            TerminationDates.propose(
                    start, LeaseType.GARAGE_PARKING, receivedOn, TerminatingParty.LANDLORD)
                .endDate())
        .isEqualTo(LocalDate.of(2026, 5, 31));
  }
}
