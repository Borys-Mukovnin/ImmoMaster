package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.internal.query.AlertQueries.EndingLease;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AlertServiceImplTest {

  private static final LocalDate DATE = LocalDate.of(2026, 1, 1);

  @Test
  @DisplayName("F-64: alerts of all sources, CRITICAL > WARNING > INFO, then by property")
  void collectsAndSortsAllSources() {
    Alert info2 = alert(AlertLevel.INFO, 2L, "i2");
    Alert info1 = alert(AlertLevel.INFO, 1L, "i1");
    Alert warningNone = alert(AlertLevel.WARNING, null, "wn");
    Alert warning3 = alert(AlertLevel.WARNING, 3L, "w3");
    Alert critical = alert(AlertLevel.CRITICAL, 9L, "c9");
    Alert info1Later = alert(AlertLevel.INFO, 1L, "i1b");

    AlertSource first = (propertyId, date) -> List.of(info2, warningNone, info1);
    AlertSource second = (propertyId, date) -> List.of(warning3, critical, info1Later);

    List<Alert> result = new AlertServiceImpl(List.of(first, second)).openAlerts(null, DATE);

    assertThat(result)
        .extracting(Alert::title)
        .containsExactly("c9", "w3", "wn", "i1", "i1b", "i2");
  }

  @Test
  @DisplayName("F-64: without sources there are no alerts")
  void noSources() {
    assertThat(new AlertServiceImpl(List.of()).openAlerts(1L, DATE)).isEmpty();
  }

  @Test
  @DisplayName("F-64: lease-end title counts the days; German date in the message")
  void leaseEndText() {
    EndingLease lease = new EndingLease(7, "V-2025-014", DATE.plusDays(1), 3, "EG_L, SP1");
    Alert tomorrow = LeaseEndAlertSource.toAlert(lease, DATE);

    assertThat(tomorrow.title()).isEqualTo("Vertragsende morgen");
    assertThat(tomorrow.message()).isEqualTo("Vertrag V-2025-014 (EG_L, SP1) endet am 02.01.2026.");
    assertThat(tomorrow.link()).isEqualTo("/leases/7");
    assertThat(tomorrow.level().label()).isEqualTo("Hinweis");
  }

  @Test
  @DisplayName(
      "F-64: alerts need level, type, title, message and an internal link with text; days >= 0")
  void validation() {
    assertThatThrownBy(() -> new Alert(AlertLevel.INFO, "X", " ", "m", null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Alert(null, "X", "t", "m", null, null, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(
            () -> new Alert(AlertLevel.INFO, "X", "t", "m", null, "javascript:alert(1)", "Los ›"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Alert(AlertLevel.INFO, "X", "t", "m", null, "//evil", "Los ›"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Alert(AlertLevel.INFO, "X", "t", "m", null, "/leases/1", null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new ReportingProperties(30).leaseEndAlertDays()).isEqualTo(30);
    assertThatThrownBy(() -> new ReportingProperties(null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ReportingProperties(-1))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Alert alert(AlertLevel level, Long propertyId, String title) {
    return Alert.withoutLink(level, "TEST", title, "message", propertyId);
  }
}
