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
      "T-31, F-47: period 2025 not released on 01.10.2026 gives \"Abrechnungsfrist endet am 31.12.2026\"")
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
                  "Musterstraße 1: Betriebskostenabrechnung 2025 – Frist nach § 556 Abs. 3 BGB"
                      + " endet am 31.12.2026. Status: OFFEN.");
          assertThat(alert.propertyId()).isEqualTo(1L);
          assertThat(alert.link()).isEqualTo("/settlements");
          assertThat(alert.linkText()).isEqualTo("Abrechnung starten ›");
        });
  }

  @Test
  @DisplayName("F-47: no alert before the warning period; CRITICAL once the deadline has passed")
  void levels() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(
                deadline(SettlementStatus.OPEN, false, false),
                deadline(SettlementStatus.CALCULATED, true, true),
                deadline(null, true, false)));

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
        .contains("endete am 31.12.2026; Nachforderungen sind ausgeschlossen. Status: BERECHNET.");
    assertThat(alerts.getLast().message()).endsWith("Status: NICHT ANGELEGT.");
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
                  "Musterstraße 1: Die Vorprüfung der Betriebskostenabrechnung 2025 meldet"
                      + " 2 Fehler, z. B. „Verbrauchswert fehlt für W_1“.");
          assertThat(alert.link()).isEqualTo("/settlements");
          assertThat(alert.linkText()).isEqualTo("Zur Vorprüfung ›");
        });
  }

  @Test
  @DisplayName(
      "F-64: no alert without errors, before the warning period or for a calculated period")
  void noIncompleteDataAlert() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(
            List.of(
                deadline(null, true, false),
                deadline(SettlementStatus.OPEN, false, false),
                deadline(SettlementStatus.CALCULATED, true, false)));
    when(precheck.precheck(1L, 2025))
        .thenReturn(precheck(item(PrecheckStatus.WARNING, "Kostenposition mit 0 €")));

    assertThat(incompleteSource.alerts(null, DATE)).isEmpty();
    // only the missing period in its warning period was checked
    verify(precheck).precheck(1L, 2025);
  }

  @Test
  @DisplayName("F-64: without deadlines in the warning period the pre-check does not run")
  void noPrecheckOutsideWarning() {
    when(deadlines.deadlines(null, DATE))
        .thenReturn(List.of(deadline(SettlementStatus.OPEN, false, false)));

    assertThat(incompleteSource.alerts(null, DATE)).isEmpty();
    verify(precheck, never()).precheck(anyLong(), anyInt());
  }
}
