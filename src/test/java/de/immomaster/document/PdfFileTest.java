package de.immomaster.document;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PdfFileTest {

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "../brief.pdf", "a/b.pdf", "a\\b.pdf"})
  @DisplayName("S-03: a file name is never empty and never contains a path")
  void rejectsPaths(String name) {
    assertThatIllegalArgumentException().isThrownBy(() -> new PdfFile(name, new byte[0]));
  }
}
