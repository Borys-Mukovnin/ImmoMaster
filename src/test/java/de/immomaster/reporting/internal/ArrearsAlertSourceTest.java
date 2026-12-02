package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.immomaster.common.Money;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.internal.ArrearsLevels.Evaluation;
import de.immomaster.reporting.internal.ArrearsServiceImpl.EvaluatedArrears;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArrearsAlertSourceTest {

  private static final LocalDate REFERENCE_DATE = LocalDate.of(2026, 2, 28);
  private static final YearMonth JAN = YearMonth.of(2026, 1);
  private static final YearMonth FEB = YearMonth.of(2026, 2);

  private final ArrearsServiceImpl service = mock(ArrearsServiceImpl.class);
  private final ArrearsAlertSource source = new ArrearsAlertSource(service);

  @Test
  @DisplayName(
      "F-61: kritisch and Warnung become alerts with a link to the rent ledger (figure 7);"
          + " Hinweis stays in the list only")
  void alertsPerLevel() {
    when(service.evaluate(null, REFERENCE_DATE))
        .thenReturn(
            List.of(
                evaluated(
                    2,
                    "Mietergemeinschaft2",
                    "OG2_R",
                    "1250.00",
                    AlertLevel.CRITICAL,
                    List.of(JAN, FEB)),
                evaluated(4, "Mieter4", "EG_R", "700.00", AlertLevel.WARNING, List.of(FEB)),
                evaluated(15, "Mieter15", "EG_L", "30.00", AlertLevel.INFO, List.of(FEB))));

    List<Alert> alerts = source.alerts(null, REFERENCE_DATE);

    assertThat(alerts)
        .extracting(
            Alert::level, Alert::type, Alert::title, Alert::message, Alert::link, Alert::linkText)
        .containsExactly(
            tuple(
                AlertLevel.CRITICAL,
                "ARREARS",
                "Mietrückstand kritisch: Mietergemeinschaft2 (OG2_R) – 1.250,00 €",
                "Warmmiete Januar und Februar 2026 offen (§ 543 Abs. 2 Nr. 3 BGB).",
                "/ledger/leases/2",
                "Zum Mietkonto ›"),
            tuple(
                AlertLevel.WARNING,
                "ARREARS",
                "Mietrückstand: Mieter4 (EG_R) – 700,00 €",
                "Offen für Februar 2026, ältester Fälligkeitstag 04.02.2026 (Warmmiete 625,00 €).",
                "/ledger/leases/4",
                "Zum Mietkonto ›"));
    assertThat(alerts).extracting(Alert::propertyId).containsOnly(7L);
  }

  @Test
  @DisplayName("F-61: without unit codes the title shows the party only")
  void withoutUnits() {
    Alert alert =
        ArrearsAlertSource.toAlert(
            evaluated(4, "Mieter4", "", "700.00", AlertLevel.WARNING, List.of(FEB)));

    assertThat(alert.title()).isEqualTo("Mietrückstand: Mieter4 – 700,00 €");
  }

  @Test
  @DisplayName("F-61: until the ledger implements arrears (#15) the source yields no alerts")
  void ledgerNotImplementedYet() {
    when(service.evaluate(null, REFERENCE_DATE))
        .thenThrow(
            new ArrearsServiceImpl.LedgerNotReadyException(
                new UnsupportedOperationException("Ledger not implemented yet: TODO #15")));

    assertThat(source.alerts(null, REFERENCE_DATE)).isEmpty();
  }

  @Test
  @DisplayName("F-61: months are listed in German, the year once per year")
  void germanMonths() {
    assertThat(ArrearsAlertSource.germanMonths(List.of(FEB))).isEqualTo("Februar 2026");
    assertThat(ArrearsAlertSource.germanMonths(List.of(JAN, FEB)))
        .isEqualTo("Januar und Februar 2026");
    assertThat(
            ArrearsAlertSource.germanMonths(
                List.of(YearMonth.of(2025, 11), YearMonth.of(2025, 12), JAN)))
        .isEqualTo("November und Dezember 2025, Januar 2026");
    assertThat(
            ArrearsAlertSource.germanMonths(
                List.of(YearMonth.of(2025, 10), YearMonth.of(2025, 11), YearMonth.of(2025, 12))))
        .isEqualTo("Oktober, November und Dezember 2025");
  }

  private static EvaluatedArrears evaluated(
      long leaseId,
      String party,
      String units,
      String amount,
      AlertLevel level,
      List<YearMonth> months) {
    LocalDate oldestDue = months.getFirst().atDay(4);
    ArrearsEntry entry =
        new ArrearsEntry(
            leaseId, "V-" + leaseId, 7, party, units, Money.of(amount), oldestDue, level);
    return new EvaluatedArrears(
        entry,
        new Evaluation(level, Money.of(amount), oldestDue, Money.of("625.00"), months, months));
  }
}
