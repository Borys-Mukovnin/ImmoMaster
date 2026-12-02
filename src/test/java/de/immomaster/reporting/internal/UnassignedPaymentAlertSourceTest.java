package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.reporting.internal.query.AlertQueries.UnassignedPayment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UnassignedPaymentAlertSourceTest {

  private static final LocalDate DATE = LocalDate.of(2026, 2, 5);

  @Test
  @DisplayName("F-64: a payment without remittance info says so")
  void withoutRemittanceInfo() {
    assertThat(message("   "))
        .isEqualTo("Eingang 05.02.2026 über 625,00 € – ohne Verwendungszweck.");
    assertThat(message(null))
        .isEqualTo("Eingang 05.02.2026 über 625,00 € – ohne Verwendungszweck.");
  }

  @Test
  @DisplayName("F-64/3.6: long remittance info is shortened to 60 characters")
  void longRemittanceInfoIsShortened() {
    String text = "x".repeat(80);

    assertThat(message(text))
        .isEqualTo(
            "Eingang 05.02.2026 über 625,00 € – Verwendungszweck „"
                + "x".repeat(59)
                + "…“ ohne erkennbaren Vertrag.");
  }

  @Test
  @DisplayName("F-64/3.6: an emoji at the cut is not split in half")
  void shortenedByCodePoints() {
    assertThat(message("😀".repeat(80))).contains("„" + "😀".repeat(59) + "…“");
  }

  @Test
  @DisplayName("F-64/3.6: an IBAN typed into the remittance info is not shown")
  void ibanInRemittanceInfoIsMasked() {
    assertThat(message("Miete DE89 3704 0044 0532 0130 00 Mai")).contains("„Miete [IBAN] Mai“");
    assertThat(message("DE89370400440532013000")).contains("„[IBAN]“");
    assertThat(message("Miete Mai 2026 Whg 4")).contains("„Miete Mai 2026 Whg 4“");
  }

  private static String message(String remittanceInfo) {
    return UnassignedPaymentAlertSource.toAlert(
            List.of(new UnassignedPayment(1, DATE, new BigDecimal("625.00"), remittanceInfo)))
        .message();
  }
}
