package de.immomaster.document;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PdfStoreIntegrationTests {

  @TempDir static Path volume;

  @DynamicPropertySource
  static void storageRoot(DynamicPropertyRegistry registry) {
    registry.add("immomaster.document.storage-root", () -> volume.toString());
  }

  @Autowired PdfRenderer renderer;
  @Autowired PdfStore store;

  @Test
  @DisplayName("F-45: a rendered letter is kept in the configured PDF volume and loaded unchanged")
  void keepsRenderedLetter() {
    byte[] pdf = renderer.render("test/pdf-report", Map.of());

    String path = store.save("settlement", pdf, 3, 41);

    assertThat(volume.resolve(path)).isRegularFile().hasBinaryContent(pdf);
    assertThat(store.load(path)).isEqualTo(pdf);
  }
}
