package de.immomaster.lease.internal;

import de.immomaster.common.time.PublicHolidays;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.TerminatingParty;
import de.immomaster.lease.TerminationProposal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;

/**
 * The statutory end of a lease after a termination, § 573c Abs. 1 BGB (F-13). Working days are
 * Monday to Saturday without the nationwide public holidays (BGH VIII ZR 206/04;
 * docs/decisions/2026-12-03-lease-termination-working-days.md), unlike the due date of rent.
 */
final class TerminationDates {

  /** Received by the 3rd working day, the month of receipt counts: it ends after the next two. */
  private static final int NOTICE_MONTHS = 2;

  private TerminationDates() {}

  /**
   * Proposes the last day of the lease.
   *
   * @param leaseStart the start of the lease, taken as the start of the tenancy
   * @param leaseType only residential leases get the extension for landlords
   * @param receivedOn the day the termination was received
   * @param terminatedBy who terminates
   * @return the proposal
   */
  static TerminationProposal propose(
      LocalDate leaseStart,
      LeaseType leaseType,
      LocalDate receivedOn,
      TerminatingParty terminatedBy) {
    YearMonth month = YearMonth.from(receivedOn);
    LocalDate thirdWorkingDay = thirdWorkingDay(month);
    int late = receivedOn.isAfter(thirdWorkingDay) ? 1 : 0;
    int extension = extensionMonths(leaseStart, leaseType, receivedOn, terminatedBy);
    LocalDate end = month.plusMonths(NOTICE_MONTHS + late + extension).atEndOfMonth();
    return new TerminationProposal(end, thirdWorkingDay, extension);
  }

  /** The 3rd day of the month that is Monday to Saturday and no nationwide holiday. */
  static LocalDate thirdWorkingDay(YearMonth month) {
    LocalDate day = month.atDay(1);
    int found = 0;
    while (true) {
      if (isWorkingDay(day) && ++found == 3) {
        return day;
      }
      day = day.plusDays(1);
    }
  }

  static boolean isWorkingDay(LocalDate day) {
    return day.getDayOfWeek() != DayOfWeek.SUNDAY && !PublicHolidays.isNationwideHoliday(day);
  }

  /**
   * § 573c Abs. 1 Satz 2 BGB: a landlord's notice grows by 3 months after 5 and by 6 months after 8
   * years since the dwelling was handed over (taken as the lease start), counted to the receipt.
   * Not for garages and parking spaces (§ 580a BGB).
   */
  static int extensionMonths(
      LocalDate leaseStart,
      LeaseType leaseType,
      LocalDate receivedOn,
      TerminatingParty terminatedBy) {
    if (terminatedBy != TerminatingParty.LANDLORD
        || leaseType != LeaseType.RESIDENTIAL
        || receivedOn.isBefore(leaseStart)) {
      return 0;
    }
    int years = Period.between(leaseStart, receivedOn).getYears();
    if (years >= 8) {
      return 6;
    }
    return years >= 5 ? 3 : 0;
  }
}
