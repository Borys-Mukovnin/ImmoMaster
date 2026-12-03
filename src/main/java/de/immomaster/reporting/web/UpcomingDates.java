package de.immomaster.reporting.web;

import de.immomaster.reporting.DashboardFigures;
import de.immomaster.settlement.SettlementDeadline;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.LongFunction;

/**
 * The dashboard card "Anstehende Termine" (figure 7, F-60): the next automatic monthly charge
 * (F-20), the next monthly deletion run (3.7) and the settlement deadlines (F-47), at most {@link
 * #MAX} entries ordered by date.
 *
 * <p>The dates follow the spec, not the cron expressions: the monthly charge is due on the 1st
 * (F-20, 3.3.2; the job itself runs daily and catches up missing months) and figure 7 shows the
 * monthly deletion run (3.7) on the same day. The deletion-run entry is a fixed reminder; the
 * proposal list it refers to comes with F-82 (#43). Meter readings due from the metering service
 * ("WVZ-Werte erfassen") are left out: no module provides that date yet.
 */
final class UpcomingDates {

  /** At most this many entries are shown. */
  static final int MAX = 5;

  private UpcomingDates() {}

  /** One line of the card. */
  record Entry(LocalDate date, String dateText, String title, String detail) {}

  /** The day of the next monthly charge and deletion run: always the 1st of the next month. */
  static LocalDate nextFirst(LocalDate referenceDate) {
    return referenceDate.withDayOfMonth(1).plusMonths(1);
  }

  /**
   * Builds the entries.
   *
   * @param referenceDate the dashboard's reference date
   * @param nextCharge the key figures on the day of the next monthly charge, for the number of
   *     leases and the monthly gross rent due
   * @param deadlines the settlement deadlines of the scope; passed ones are left out (they are
   *     alerts)
   * @param propertyName the name of a property, or null if only one property is shown
   */
  static List<Entry> of(
      LocalDate referenceDate,
      DashboardFigures nextCharge,
      List<SettlementDeadline> deadlines,
      LongFunction<String> propertyName) {
    LocalDate firstOfNextMonth = nextFirst(referenceDate);
    List<Entry> entries = new ArrayList<>();
    if (nextCharge.activeLeases() > 0) {
      entries.add(
          entry(
              firstOfNextMonth,
              "Automatische Sollstellung "
                  + firstOfNextMonth.getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN),
              nextCharge.activeLeases()
                  + (nextCharge.activeLeases() == 1 ? " Vertrag" : " Verträge")
                  + " · "
                  + nextCharge.grossRent().format()));
    }
    entries.add(entry(firstOfNextMonth, "Monatlicher Löschlauf", "Vorschlagsliste prüfen (3.7)"));
    deadlines.stream()
        .filter(d -> !d.expired())
        .map(d -> {
          String name = propertyName == null ? null : propertyName.apply(d.propertyId());
          return entry(
              d.deadline(),
              "Frist Betriebskostenabrechnung " + d.year(),
              "§ 556 Abs. 3 BGB" + (name == null ? "" : " · " + name));
        })
        .forEach(entries::add);
    // Stable sort: on the same day the charge comes before the deletion run, as in figure 7.
    return entries.stream().sorted(Comparator.comparing(Entry::date)).limit(MAX).toList();
  }

  private static Entry entry(LocalDate date, String title, String detail) {
    return new Entry(date, DashboardView.GERMAN_DATE.format(date), title, detail);
  }
}
