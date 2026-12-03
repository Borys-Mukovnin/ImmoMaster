package de.immomaster.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PdfFileTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        ".pdf",
        "brief",
        "../brief.pdf",
        "a/b.pdf",
        "a\\b.pdf",
        "a:b.pdf",
        "a?.pdf"
      })
  @DisplayName("S-03: a file name ends in .pdf and has no path or forbidden character")
  void rejectsInvalidNames(String name) {
    assertThatIllegalArgumentException().isThrownBy(() -> new PdfFile(name, new byte[0]));
  }

  @ParameterizedTest
  @ValueSource(strings = {"Abrechnung 2025 Müller jun..pdf", "Mieter4.PDF"})
  @DisplayName("S-03: names of tenants with umlauts, spaces and dots are allowed")
  void acceptsNames(String name) {
    assertThat(new PdfFile(name, new byte[0]).fileName()).isEqualTo(name);
  }
}
