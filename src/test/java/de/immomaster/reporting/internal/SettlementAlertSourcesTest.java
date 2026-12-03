package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.settlement.PrecheckCheck;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** F-47 and F-64 alerts with mocked settlement services: reporting only presents the deadlines. */
class SettlementAlertSourcesTest {

  private static final LocalDate DATE = LocalDate.of(2026, 10, 1);
  private static final LocalDate DEADLINE = LocalDate.of(2026, 12, 31);

  private final SettlementDeadlineService deadlines = mock(SettlementDeadlineService.class);
  private final PrecheckService precheck = mock(PrecheckService.class);
  private final PropertyService properties = mock(PropertyService.class);
  private final SettlementDeadlineAlertSource deadlineSource =
      new SettlementDeadlineAlertSource(deadlines, properties);
  private final IncompleteSettlementDataAlertSource incompleteSource =
      new IncompleteSettlementDataAlertSource(deadlines, precheck, properties);

  @BeforeEach
  void setUp() {
    when(properties.findById(anyLong()))
        .thenReturn(Optional.of(new PropertySummary(1L, "Musterstraße 1", null, true)));
  }

  private static SettlementDeadline deadline(
      SettlementStatus status, boolean warning, boolean expired) {
    return new SettlementDeadline(
        1, 2025, status == null ? null : 7L, status, DEADLINE, warning, expired);
  }

  private static PrecheckResult precheck(PrecheckItem... items) {
    return new PrecheckResult(1, 2025, DateRange.ofYear(2025), List.of(items), Set.of());
  }

  private static PrecheckItem item(PrecheckStatus status, String message) {
    return new PrecheckItem(PrecheckCheck.INVOICES, status, message, null, "INVOICES:" + message);
  }

  @Test
  @DisplayName(
      "T-31, F-47: period 2025 not released on 01.10.2026 gives \"Abrechnungsfrist endet am"
          + " 31.12.2026\"")
  void t31() {
    when(deadlines.deadlines(1L, DATE))
        .thenReturn(List.of(deadline(SettlementStatus.OPEN, true, false)));

    assertThat(deadlineSource.alerts(1L, DATE))
        .singleElement()
        .satisfies(alert -> {
          assertThat(alert.level()).isEqualTo(AlertLevel.WARNING);
          assertThat(alert.type()).isEqualTo("SETTLEMENT_DEADLINE");
          assertThat(alert.title()).isEqualTo("Abrechnungsfrist endet am 31.12.2026");
          assertThat(alert.message())
              .isEqualTo(
                  "Betriebskostenabrechnung 2025 – Frist nach § 556 Abs. 3 BGB endet am"
                      + " 31.12.2026. Status: OFFEN.");
          assertThat(alert.propertyId()).isEqualTo(1L);
          assertThat(alert.link()).isEqualTo("/settlements");
          assertThat(alert.linkText()).isEqualTo("Abrechnung starten ›");
        });
  }

  @Test
  @DisplayName("F-47: before the warning period an INFO banner as in figure 7")
  void infoBeforeWarning() {
    when(deadlines.deadlines(1L, DATE))
        .thenReturn(List.of(deadline(SettlementStatus.OPEN, false, false)));

    assertThat(deadlineSource.alerts(1L, DATE))
        .extracting(Alert::level, Alert::title, Alert::message)
        .containsExactly(
            tuple(
                AlertLevel.INFO,
                "Betriebskostenabrechnung 2025",
                "Frist nach § 556 Abs. 3 BGB endet am 31.12.2026. Status: OFFEN."));
  }

  @Test
  @DisplayName(
      "F-47: CRITICAL once the deadline has passed; all properties name the property; status"
          + " labels")
  void levels() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(
                deadline(SettlementStatus.CALCULATED, true, true), deadline(null, true, false)));

    List<Alert> alerts = deadlineSource.alerts(null, DATE);

    assertThat(alerts)
        .extracting(Alert::level, Alert::title, Alert::linkText)
        .containsExactly(
            tuple(
                AlertLevel.CRITICAL,
                "Abrechnungsfrist abgelaufen am 31.12.2026",
                "Zur Abrechnung ›"),
            tuple(
                AlertLevel.WARNING,
                "Abrechnungsfrist endet am 31.12.2026",
                "Abrechnung starten ›"));
    assertThat(alerts.getFirst().message())
        .isEqualTo(
            "Musterstraße 1: Betriebskostenabrechnung 2025 – Frist nach § 556 Abs. 3 BGB endete"
                + " am 31.12.2026; Nachforderungen sind grundsätzlich ausgeschlossen. Status:"
                + " BERECHNET.");
    assertThat(alerts.getLast().message())
        .startsWith("Musterstraße 1: ")
        .endsWith("Status: NICHT ANGELEGT.");
  }

  @Test
  @DisplayName(
      "F-64: open settlement with pre-check errors during the deadline warning gives a WARNING")
  void incompleteData() {
    when(deadlines.deadlines(1L, DATE))
        .thenReturn(List.of(deadline(SettlementStatus.OPEN, true, false)));
    when(precheck.precheck(1L, 2025))
        .thenReturn(
            precheck(
                item(PrecheckStatus.OK, "Umlageschlüssel vollständig"),
                item(PrecheckStatus.WARNING, "Kostenposition mit 0 €"),
                item(PrecheckStatus.ERROR, "Verbrauchswert fehlt für W_1"),
                item(PrecheckStatus.ERROR, "Beleg ohne Umlageschlüssel")));

    assertThat(incompleteSource.alerts(1L, DATE))
        .singleElement()
        .satisfies(alert -> {
          assertThat(alert.level()).isEqualTo(AlertLevel.WARNING);
          assertThat(alert.type()).isEqualTo("INCOMPLETE_SETTLEMENT_DATA");
          assertThat(alert.title()).isEqualTo("Unvollständige Abrechnungsdaten 2025");
          assertThat(alert.message())
              .isEqualTo(
                  "Die Vorprüfung der Betriebskostenabrechnung 2025 meldet 2 Fehler, z. B."
                      + " „Verbrauchswert fehlt für W_1“.");
          assertThat(alert.link()).isEqualTo("/settlements");
          assertThat(alert.linkText()).isEqualTo("Zur Vorprüfung ›");
        });
  }

  @Test
  @DisplayName("F-64: also for a missing period and after the deadline has passed")
  void incompleteDataMissingOrExpired() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(deadline(null, true, false), deadline(SettlementStatus.OPEN, true, true)));
    when(precheck.precheck(1L, 2025))
        .thenReturn(precheck(item(PrecheckStatus.ERROR, "Keine Gradtagtabelle")));

    assertThat(incompleteSource.alerts(null, DATE))
        .hasSize(2)
        .allSatisfy(alert ->
            assertThat(alert.message())
                .isEqualTo(
                    "Musterstraße 1: Die Vorprüfung der Betriebskostenabrechnung 2025 meldet"
                        + " 1 Fehler, z. B. „Keine Gradtagtabelle“."));
  }

  @Test
  @DisplayName("F-64: no alert without errors or for a calculated period")
  void noIncompleteDataAlert() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(
                deadline(null, true, false), deadline(SettlementStatus.CALCULATED, true, false)));
    when(precheck.precheck(1L, 2025))
        .thenReturn(precheck(item(PrecheckStatus.WARNING, "Kostenposition mit 0 €")));

    assertThat(incompleteSource.alerts(null, DATE)).isEmpty();
    // only the missing period was checked, a calculated one has passed the pre-check
    verify(precheck).precheck(1L, 2025);
  }

  @Test
  @DisplayName("F-64: before the deadline warning the pre-check does not run")
  void noPrecheckOutsideWarning() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(List.of(deadline(SettlementStatus.OPEN, false, false)));

    assertThat(incompleteSource.alerts(null, DATE)).isEmpty();
    verify(precheck, never()).precheck(anyLong(), anyInt());
  }

  @Test
  @DisplayName("F-47, F-64: the view of all properties skips deactivated ones; chosen, they show")
  void deactivatedProperty() {
    when(properties.findById(2L))
        .thenReturn(Optional.of(new PropertySummary(2L, "Verkauft", null, false)));
    SettlementDeadline sold =
        new SettlementDeadline(2, 2025, 8L, SettlementStatus.OPEN, DEADLINE, true, false);
    when(deadlines.deadlines(null, DATE)).thenReturn(List.of(sold));
    when(deadlines.deadlines(2L, DATE)).thenReturn(List.of(sold));
    when(precheck.precheck(2L, 2025))
        .thenReturn(precheck(item(PrecheckStatus.ERROR, "Keine Gradtagtabelle")));

    assertThat(deadlineSource.alerts(null, DATE)).isEmpty();
    assertThat(incompleteSource.alerts(null, DATE)).isEmpty();
    assertThat(deadlineSource.alerts(2L, DATE)).hasSize(1);
    assertThat(incompleteSource.alerts(2L, DATE)).hasSize(1);
  }
}
