package de.immomaster.document;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PdfRendererIntegrationTests {

  @Autowired PdfRenderer renderer;

  @Test
  @DisplayName("F-44: the application's own template engine renders PDFs outside a web request")
  void rendersWithApplicationTemplateEngine() throws Exception {
    byte[] pdf = renderer.render("test/pdf-report", Map.of());

    try (var document = Loader.loadPDF(pdf)) {
      assertThat(new PDFTextStripper().getText(document)).contains("Prüfbericht 2025");
    }
  }
}
