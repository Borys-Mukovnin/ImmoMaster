package de.immomaster.reporting.internal;

import de.immomaster.common.Money;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.internal.query.AlertQueries;
import de.immomaster.reporting.internal.query.AlertQueries.UnassignedPayment;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * F-64, F-21 (figure 7): one WARNING alert for all payments nobody has assigned to a lease yet,
 * linking to the clarification list. Such payments belong to no property, so the alert shows in
 * every dashboard view (decision {@code
 * docs/decisions/2026-12-02-reporting-alerts-without-property.md}).
 */
@Component
class UnassignedPaymentAlertSource implements AlertSource {

  static final String TYPE = "UNASSIGNED_PAYMENT";

  /** Remittance info is free text from the payer; shown shortened, as a hint only. */
  static final int MAX_REMITTANCE_LENGTH = 60;

  /**
   * Country code, check digits and 11–30 upper-case letters or digits, optionally grouped by
   * spaces. Case-sensitive, so ordinary words after an IBAN ("… 00 Mai") stay.
   */
  private static final Pattern IBAN_LIKE =
      Pattern.compile("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}\\b");

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final AlertQueries queries;

  UnassignedPaymentAlertSource(AlertQueries queries) {
    this.queries = queries;
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    List<UnassignedPayment> payments = queries.unassignedPayments(referenceDate);
    if (payments.isEmpty()) {
      return List.of();
    }
    return List.of(toAlert(payments));
  }

  static Alert toAlert(List<UnassignedPayment> payments) {
    String title;
    String message;
    UnassignedPayment oldest = payments.getFirst();
    if (payments.size() == 1) {
      title = "1 Zahlung ohne Zuordnung";
      message =
          "Eingang %s über %s – %s."
              .formatted(
                  GERMAN_DATE.format(oldest.paymentDate()),
                  Money.of(oldest.amount()).format(),
                  remittance(oldest.remittanceInfo()));
    } else {
      Money total = Money.sum(payments.stream().map(p -> Money.of(p.amount())).toList());
      title = payments.size() + " Zahlungen ohne Zuordnung";
      message =
          "Zusammen %s, ältester Eingang %s."
              .formatted(total.format(), GERMAN_DATE.format(oldest.paymentDate()));
    }
    return new Alert(
        AlertLevel.WARNING, TYPE, title, message, null, "/ledger/payments/open", "Klärungsliste ›");
  }

  private static String remittance(String remittanceInfo) {
    if (remittanceInfo == null || remittanceInfo.isBlank()) {
      return "ohne Verwendungszweck";
    }
    // Payers sometimes type their IBAN into the free text; never show it (3.6).
    String text =
        IBAN_LIKE.matcher(remittanceInfo.strip().replaceAll("\\s+", " ")).replaceAll("[IBAN]");
    if (text.codePointCount(0, text.length()) > MAX_REMITTANCE_LENGTH) {
      // Cut by code points, so an emoji is never split in half.
      text =
          text.substring(0, text.offsetByCodePoints(0, MAX_REMITTANCE_LENGTH - 1)).stripTrailing()
              + "…";
    }
    return "Verwendungszweck „" + text + "“ ohne erkennbaren Vertrag";
  }
}
