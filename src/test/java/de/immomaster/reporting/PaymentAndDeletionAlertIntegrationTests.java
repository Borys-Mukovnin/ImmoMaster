package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-64 alerts for unassigned payments (F-21) and deletion runs (3.7) against {@code
 * reporting/payment-deletion-alerts.sql}. Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/payment-deletion-alerts.sql")
class PaymentAndDeletionAlertIntegrationTests {

  private static final String PAYMENTS = "UNASSIGNED_PAYMENT";
  private static final String DELETIONS = "DELETION_RUN";

  @Autowired AlertService alerts;

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-64: no unassigned payment up to the reference date → no alert")
  void noUnassignedPayment() {
    assertThat(ofType(LocalDate.of(2026, 2, 4), PAYMENTS)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName(
      "F-64: one unassigned payment → WARNING with date, amount and remittance info, no IBAN"
          + " (figure 7)")
  void oneUnassignedPayment() {
    assertThat(ofType(LocalDate.of(2026, 2, 5), PAYMENTS))
        .extracting(
            Alert::level,
            Alert::title,
            Alert::message,
            Alert::propertyId,
            Alert::link,
            Alert::linkText)
        .containsExactly(
            tuple(
                AlertLevel.WARNING,
                "1 Zahlung ohne Zuordnung",
                "Eingang 05.02.2026 über 625,00 € – Verwendungszweck „Miete“ ohne erkennbaren"
                    + " Vertrag.",
                null,
                "/ledger/payments/open",
                "Klärungsliste ›"));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-64: several unassigned payments → one WARNING with count, total and oldest date")
  void severalUnassignedPayments() {
    assertThat(ofType(LocalDate.of(2026, 2, 28), PAYMENTS))
        .extracting(Alert::title, Alert::message)
        .containsExactly(
            tuple(
                "3 Zahlungen ohne Zuordnung", "Zusammen 1.875,00 €, ältester Eingang 05.02.2026."));
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName(
      "F-64: unassigned payments belong to no property, so they show in every property view too")
  void unassignedPaymentsInPropertyView() {
    assertThat(alerts.openAlerts(424242L, LocalDate.of(2026, 2, 28)))
        .extracting(Alert::type)
        .contains(PAYMENTS);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName(
      "F-64: ADMIN sees one INFO per PROPOSED deletion run detected up to the reference date"
          + " (German time); confirmed, executed and cancelled runs don't alert")
  void proposedDeletionRunsForAdmin() {
    assertThat(ofType(LocalDate.of(2026, 2, 28), DELETIONS)).isEmpty();
    assertThat(ofType(LocalDate.of(2026, 3, 31), DELETIONS))
        .extracting(Alert::level, Alert::title, Alert::message, Alert::link, Alert::linkText)
        .containsExactly(
            tuple(
                AlertLevel.INFO,
                "Fällige Löschungen",
                "Löschvorschlag vom 01.03.2026 mit 3 Datensätzen wartet auf Bestätigung.",
                "/admin/deletions",
                "Zum Löschlauf ›"),
            tuple(
                AlertLevel.INFO,
                "Fällige Löschungen",
                "Löschvorschlag vom 05.03.2026 mit 1 Datensatz wartet auf Bestätigung.",
                "/admin/deletions",
                "Zum Löschlauf ›"));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-64: CLERK does not see deletion alerts (only ADMIN can confirm)")
  void noDeletionAlertForClerk() {
    assertThat(ofType(LocalDate.of(2026, 3, 31), DELETIONS)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-64: MANAGEMENT does not see deletion alerts (only ADMIN can confirm)")
  void noDeletionAlertForManagement() {
    assertThat(ofType(LocalDate.of(2026, 3, 31), DELETIONS)).isEmpty();
  }

  @Test
  @DisplayName("F-64: without a logged-in user (e.g. a background job) no deletion alert")
  void noDeletionAlertWithoutUser() {
    assertThat(ofType(LocalDate.of(2026, 3, 31), DELETIONS)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-64: deletion runs belong to no property, so ADMIN sees them in a property view")
  void deletionAlertInPropertyView() {
    assertThat(alerts.openAlerts(424242L, LocalDate.of(2026, 3, 31)))
        .filteredOn(alert -> alert.type().equals(DELETIONS))
        .hasSize(2);
  }

  private List<Alert> ofType(LocalDate referenceDate, String type) {
    return alerts.openAlerts(null, referenceDate).stream()
        .filter(alert -> alert.type().equals(type))
        .toList();
  }
}
