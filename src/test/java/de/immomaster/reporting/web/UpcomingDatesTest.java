package de.immomaster.reporting.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.reporting.DashboardFigures;
import de.immomaster.reporting.web.UpcomingDates.Entry;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UpcomingDatesTest {

  private static final LocalDate FEB_28 = LocalDate.of(2026, 2, 28);

  private static DashboardFigures figures(int leases, String grossRent) {
    return new DashboardFigures(
        null,
        FEB_28,
        leases,
        0,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        0,
        0,
        BigDecimal.ZERO,
        Map.of(),
        Money.ZERO,
        Money.ZERO,
        Money.ZERO,
        Money.of(grossRent),
        null,
        Money.ZERO,
        Money.ZERO);
  }

  private static SettlementDeadline deadline(long property, int year, LocalDate date) {
    return new SettlementDeadline(property, year, null, SettlementStatus.OPEN, date, false, false);
  }

  @Test
  @DisplayName("F-60: entries of figure 7 ordered by date, charge before deletion run")
  void figureSeven() {
    List<Entry> entries =
        UpcomingDates.of(
            FEB_28,
            figures(6, "4160.00"),
            List.of(deadline(9001, 2025, LocalDate.of(2026, 12, 31))),
            null);

    assertThat(entries)
        .extracting(Entry::dateText, Entry::title, Entry::detail)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "01.03.2026", "Automatische Sollstellung März", "6 Verträge · 4.160,00 €"),
            org.assertj.core.groups.Tuple.tuple(
                "01.03.2026", "Monatlicher Löschlauf", "Vorschlagsliste prüfen (3.7)"),
            org.assertj.core.groups.Tuple.tuple(
                "31.12.2026", "Frist Betriebskostenabrechnung 2025", "§ 556 Abs. 3 BGB"));
  }

  @Test
  @DisplayName("F-60: in December the next charge and deletion run are on 1 January")
  void monthRollover() {
    List<Entry> entries =
        UpcomingDates.of(LocalDate.of(2026, 12, 15), figures(1, "850.00"), List.of(), null);

    assertThat(entries)
        .extracting(Entry::dateText, Entry::title, Entry::detail)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "01.01.2027", "Automatische Sollstellung Januar", "1 Vertrag · 850,00 €"),
            org.assertj.core.groups.Tuple.tuple(
                "01.01.2027", "Monatlicher Löschlauf", "Vorschlagsliste prüfen (3.7)"));
  }

  @Test
  @DisplayName("F-60: the next charge also follows on the 1st itself, never on the same day")
  void onTheFirst() {
    assertThat(UpcomingDates.of(LocalDate.of(2026, 3, 1), figures(2, "1.00"), List.of(), null))
        .first()
        .extracting(Entry::date)
        .isEqualTo(LocalDate.of(2026, 4, 1));
  }

  @Test
  @DisplayName("F-60: at most five entries, sorted by date; passed deadlines are left out")
  void limitAndOrder() {
    List<SettlementDeadline> deadlines =
        List.of(
            deadline(1, 2025, LocalDate.of(2026, 12, 31)),
            deadline(2, 2024, LocalDate.of(2026, 2, 27)),
            deadline(3, 2025, LocalDate.of(2026, 6, 30)),
            deadline(4, 2025, LocalDate.of(2026, 2, 28)),
            deadline(5, 2025, LocalDate.of(2026, 9, 30)),
            deadline(6, 2025, LocalDate.of(2026, 10, 31)));

    List<Entry> entries =
        UpcomingDates.of(FEB_28, figures(3, "10.00"), deadlines, id -> "Haus " + id);

    assertThat(entries).hasSize(UpcomingDates.MAX);
    assertThat(entries)
        .extracting(Entry::date)
        .containsExactly(
            LocalDate.of(2026, 2, 28),
            LocalDate.of(2026, 3, 1),
            LocalDate.of(2026, 3, 1),
            LocalDate.of(2026, 6, 30),
            LocalDate.of(2026, 9, 30));
    assertThat(entries.getFirst().detail()).isEqualTo("§ 556 Abs. 3 BGB · Haus 4");
    assertThat(entries).extracting(Entry::detail).noneMatch(d -> d.endsWith("Haus 2"));
  }

  @Test
  @DisplayName("F-60: without active leases and deadlines only the deletion run is left")
  void nothingElse() {
    assertThat(UpcomingDates.of(FEB_28, figures(0, "0.00"), List.of(), null))
        .extracting(Entry::title)
        .containsExactly("Monatlicher Löschlauf");
  }
}
