package de.immomaster.ledger.web;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.internal.LeaseOption;
import de.immomaster.ledger.internal.LeaseOptions;
import de.immomaster.ledger.web.PaymentProposals.Proposal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** German texts of the payment pages, incl. the result of saving (UC-07 step 5). */
@Component
class PaymentResults {

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.uuuu");
  private static final Map<ChargeType, String> TYPES = new EnumMap<>(ChargeType.class);

  static {
    TYPES.put(ChargeType.BASE_RENT, "Kaltmiete");
    TYPES.put(ChargeType.ADDITIONAL_RENT, "Zusatzmiete");
    TYPES.put(ChargeType.PREPAYMENT_OPERATING, "Vorauszahlung Betriebskosten");
    TYPES.put(ChargeType.PREPAYMENT_HEATING, "Vorauszahlung Heizkosten");
    TYPES.put(ChargeType.PREPAYMENT_UTILITIES, "Vorauszahlung Hausstrom/Wasser");
    TYPES.put(ChargeType.SETTLEMENT_BALANCE, "Abrechnungssaldo");
  }

  private final LeaseOptions options;

  PaymentResults(LeaseOptions options) {
    this.options = options;
  }

  /** Charge types with their German names, in the order of {@link ChargeType}. */
  static Map<ChargeType, String> types() {
    return TYPES;
  }

  /**
   * What was saved, with the new balance and arrears of the lease. They are as of today, or of the
   * payment date if that is later, so the payment always counts.
   */
  String saved(Money amount, LocalDate paymentDate, Proposal proposal, LocalDate today) {
    String payment = "Zahlung über " + amount.format() + " vom " + paymentDate.format(DATE);
    Long leaseId = proposal.leaseId();
    if (leaseId == null) {
      return payment + " gespeichert. Sie bleibt offen und steht in der Klärungsliste.";
    }
    String leaseNumber =
        proposal.options().stream()
            .filter(o -> o.leaseId() == leaseId)
            .map(LeaseOption::leaseNumber)
            .findFirst()
            .orElseThrow();
    LocalDate referenceDate = paymentDate.isAfter(today) ? paymentDate : today;
    String balance =
        options.balance(leaseId, referenceDate).map(PaymentResults::balance).orElse("");
    return payment + " gespeichert und Vertrag " + leaseNumber + " zugeordnet." + balance;
  }

  private static String balance(LeaseBalance balance) {
    return " Stand zum "
        + balance.referenceDate().format(DATE)
        + ": Saldo "
        + balance.balance().format()
        + ", Rückstand "
        + balance.arrears().format()
        + ".";
  }

  /** Why a payment was not saved: no lease chosen, or the preview is not the one that was shown. */
  static String notConfirmed(Proposal proposal) {
    return proposal.choice() == null
        ? "Noch nicht gespeichert: Bitte einen Vertrag auswählen."
        : "Noch nicht gespeichert: Die Angaben oder die Verrechnung haben sich geändert. Bitte die"
            + " Vorschau prüfen und erneut speichern.";
  }
}
