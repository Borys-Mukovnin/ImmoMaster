package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PaymentCandidatesTest {

  @Test
  @DisplayName("F-21: lease-number candidates are words with a digit, trimmed of punctuation")
  void candidates() {
    assertThat(PaymentService.candidates("Miete März 2025, Vertrag V-2025-014. (EG_L) Nr.#V-1-1"))
        .containsExactly("2025", "V-2025-014", "V-1-1")
        .doesNotContain("Miete", "EG_L", "Nr.");
  }

  @Test
  @DisplayName("F-21: duplicates and short words are skipped; at most 20 lookups")
  void limits() {
    assertThat(PaymentService.candidates("V1 V-2025-014 v-2025-014 V-2025-014"))
        .containsExactly("V-2025-014", "v-2025-014");
    String many =
        IntStream.range(100, 140).mapToObj(Integer::toString).collect(Collectors.joining(" "));
    assertThat(PaymentService.candidates(many)).hasSize(20).startsWith("100");
  }
}
