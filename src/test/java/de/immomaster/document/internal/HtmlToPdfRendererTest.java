package de.immomaster.document.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.sun.net.httpserver.HttpServer;
import de.immomaster.document.PdfFile;
import de.immomaster.document.PdfRenderer;
import de.immomaster.document.PdfRenderingException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.verapdf.gf.foundry.VeraGreenfieldFoundryProvider;
import org.verapdf.pdfa.Foundries;
import org.verapdf.pdfa.flavours.PDFAFlavour;

/** F-44, F-45, S-03: PDF generation with the letter and report frames, without Spring or DB. */
class HtmlToPdfRendererTest {

  private static final double POINTS_PER_MM = 72 / 25.4;

  private final PdfRenderer renderer = new HtmlToPdfRenderer(templateEngine());

  @Test
  @DisplayName("F-45: a letter contains the model's text with umlauts, ß, € and a long dash")
  void rendersText() throws IOException {
    byte[] pdf = renderer.render("test/pdf-letter", letter());

    try (PDDocument document = Loader.loadPDF(pdf)) {
      assertThat(new PDFTextStripper().getText(document))
          .contains("Betriebskostenabrechnung 2025 – Fachinformatikerstraße 31, EG_R")
          .contains("Herr Jörg Müßig")
          .contains("42651 Solingen")
          .contains("Datum 03.12.2026")
          .contains("Sehr geehrter Herr Müßig,")
          .contains("348,88 €")
          .contains("Position 1 – Straßenreinigung");
      assertThat(document.getDocumentInformation().getTitle())
          .isEqualTo("Betriebskostenabrechnung 2025 – Fachinformatikerstraße 31, EG_R");
    }
  }

  @Test
  @DisplayName("S-03: letters and reports are valid PDF/A-2b according to veraPDF")
  void isPdfA() throws Exception {
    Map<String, Object> withImage = letter();
    withImage.put("image", PIXEL);

    assertPdfA(renderer.render("test/pdf-letter", withImage));
    assertPdfA(renderer.render("test/pdf-report", Map.of()));
  }

  @Test
  @DisplayName("S-03: every page is A4, all fonts are embedded, pages are numbered")
  void pagesAndFonts() throws IOException {
    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", letter()))) {
      int pages = document.getNumberOfPages();
      assertThat(pages).isGreaterThanOrEqualTo(3);
      for (int i = 0; i < pages; i++) {
        PDPage page = document.getPage(i);
        assertThat(page.getMediaBox().getWidth() / POINTS_PER_MM).isCloseTo(210, within(0.5));
        assertThat(page.getMediaBox().getHeight() / POINTS_PER_MM).isCloseTo(297, within(0.5));
        for (var name : page.getResources().getFontNames()) {
          PDFont font = page.getResources().getFont(name);
          assertThat(font.isEmbedded()).as(font.getName()).isTrue();
        }
        assertThat(textOf(document, i + 1)).contains("Seite " + (i + 1) + " von " + pages);
      }
      // The table continues on the last page and repeats its head there.
      assertThat(textOf(document, pages)).contains("Kostenposition").contains("2.411,12 €");
    }
  }

  @Test
  @DisplayName("F-45: address, date and subject are where DIN 5008 form B expects them")
  void followsDin5008() throws IOException {
    Map<String, Object> model = letter();
    model.put(
        "recipient",
        List.of(
            "Zeile eins", "Zeile zwei", "Zeile drei", "Zeile vier", "Zeile fünf", "Zeile sechs"));

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      // Window of the envelope: 20 to 105 mm from the left, 45 to 90 mm from the top.
      Position sender = positionOf(document, "Hausverwaltung");
      assertThat(sender.left).isCloseTo(25, within(0.5));
      assertThat(sender.baseline).isBetween(45.0, 62.7);
      Position firstLine = positionOf(document, "Zeile eins");
      assertThat(firstLine.left).isCloseTo(25, within(0.5));
      assertThat(firstLine.baseline).isBetween(62.7, 68.0);
      assertThat(positionOf(document, "Zeile sechs").baseline).isLessThan(90);
      Position info = positionOf(document, "Datum");
      assertThat(info.left).isCloseTo(125, within(0.5));
      assertThat(info.baseline).isBetween(50.0, 56.0);
      Position subject = positionOf(document, "Betriebskostenabrechnung");
      assertThat(subject.left).isCloseTo(25, within(0.5));
      assertThat(subject.baseline).isBetween(98.5, 104.0);
    }
  }

  @Test
  @DisplayName("F-45, T-19: a long recipient wraps and stays inside the envelope window")
  void wrapsLongRecipient() throws IOException {
    Map<String, Object> model = letter();
    model.put(
        "recipient",
        List.of(
            "Frau Cécile Mieter14a-Musterfrau, Herr Damiano Mieter14b-Mustermann",
            "Fachinformatikerstraße 31",
            "42651 Solingen"));

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      double firstLine = positionOf(document, "Frau Cécile").baseline;
      Position wrapped = positionOf(document, "Mieter14b-Mustermann");
      assertThat(wrapped.baseline).isGreaterThan(firstLine + 3);
      assertThat(wrapped.left).isLessThan(105);
      assertThat(positionOf(document, "42651 Solingen").baseline).isBetween(firstLine, 90.0);
    }
  }

  @Test
  @DisplayName("F-45, T-29: the amounts of a six-column allocation table stay on the page")
  void wideTableFitsThePage() throws IOException {
    byte[] pdf =
        renderer.render("test/pdf-wide-table", Map.of("recipient", List.of("Herr Mieter4")));

    try (PDDocument document = Loader.loadPDF(pdf)) {
      for (String amount : List.of("11.294,96 €", "141.255,000", "28.835,000", "2.411,12 €")) {
        assertThat(positionOf(document, amount).right).as(amount).isLessThanOrEqualTo(190);
      }
    }
  }

  @Test
  @DisplayName("F-45: a long return address wraps upwards and stays in its zone")
  void wrapsLongSender() throws IOException {
    Map<String, Object> model = letter();
    model.put(
        "sender",
        "Hausverwaltung Musterfrau & Mustermann GmbH, Fachinformatikerstraße 31, 42999 Solingen");

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      Position start = positionOf(document, "Hausverwaltung");
      Position end = positionOf(document, "42999 Solingen");
      assertThat(start.baseline).isGreaterThan(45).isLessThan(end.baseline);
      assertThat(end.baseline).isLessThan(62.7);
      assertThat(end.right).isLessThan(105);
    }
  }

  @Test
  @DisplayName("F-45: nine address lines still fit into the window")
  void fitsManyRecipientLines() throws IOException {
    Map<String, Object> model = letter();
    model.put("recipient", IntStream.rangeClosed(1, 9).mapToObj(i -> "Adresszeile " + i).toList());

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      assertThat(positionOf(document, "Adresszeile 9").baseline).isLessThan(90);
    }
  }

  @Test
  @DisplayName("F-45: templates can use own styles, any font family and any variable name")
  void templatesAreIndependentOfTheFrame() throws IOException {
    Map<String, Object> model = letter();
    model.put("content", "eigener Wert");
    model.put("info", "eigene Info");

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      assertThat(textOf(document, 1))
          .containsPattern("Rechts\s+Code\s+Serif")
          .contains("Inhalt: eigener Wert, eigene Info")
          .doesNotContain(".own");
      assertThat(positionOf(document, "Serif").right).isCloseTo(190, within(0.5));
    }
  }

  @Test
  @DisplayName("NF-23: a letter takes at most 3 seconds")
  void isFastEnough() {
    renderer.render("test/pdf-letter", letter()); // the first one loads classes and fonts
    Instant start = Instant.now();
    renderer.render("test/pdf-letter", letter());
    assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
  }

  @Test
  @DisplayName("3.7: text from the database is never interpreted as HTML")
  void escapesText() throws IOException {
    Map<String, Object> model = letter();
    model.put("salutation", "Hallo <b>Müller</b> & Söhne");

    try (PDDocument document = Loader.loadPDF(renderer.render("test/pdf-letter", model))) {
      assertThat(new PDFTextStripper().getText(document)).contains("Hallo <b>Müller</b> & Söhne");
    }
  }

  @Test
  @DisplayName("3.7: rendering loads nothing from the network or the file system")
  void loadsNothingExternal() throws IOException {
    var requests = new AtomicInteger();
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext(
        "/",
        exchange -> {
          requests.incrementAndGet();
          exchange.sendResponseHeaders(404, -1);
          exchange.close();
        });
    server.start();
    try {
      Map<String, Object> model = letter();
      model.put("image", "http://127.0.0.1:" + server.getAddress().getPort() + "/a.png");
      renderer.render("test/pdf-letter", model);
      assertThat(requests).hasValue(0);
    } finally {
      server.stop(0);
    }
  }

  @Test
  @DisplayName("F-45: a failing template is reported with its name, without data of the tenant")
  void reportsFailure() {
    assertThatThrownBy(() -> renderer.render("test/does-not-exist", letter()))
        .isInstanceOf(PdfRenderingException.class)
        .hasMessage("PDF could not be created from test/does-not-exist")
        .hasCauseInstanceOf(Exception.class);
  }

  @Test
  @DisplayName("S-03, NF-24: 50 letters are rendered and packed into one ZIP in time")
  void packsBatch() throws IOException {
    renderer.render("test/pdf-letter", letter()); // warm-up
    Instant start = Instant.now();
    List<PdfFile> files = new ArrayList<>();
    for (int i = 1; i <= 50; i++) {
      files.add(
          new PdfFile(
              "Abrechnung_Müßig_" + i + ".pdf", renderer.render("test/pdf-letter", letter())));
    }
    byte[] zip = renderer.zip(files);

    assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(60));
    List<String> names = new ArrayList<>();
    try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
      for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
        names.add(entry.getName());
        assertThat(in.readAllBytes()).isEqualTo(files.get(names.size() - 1).content());
      }
    }
    assertThat(names).containsExactlyElementsOf(files.stream().map(PdfFile::fileName).toList());
  }

  @Test
  @DisplayName("S-03: an empty archive and duplicate file names are rejected")
  void rejectsInvalidArchive() {
    assertThatIllegalArgumentException().isThrownBy(() -> renderer.zip(List.of()));
    var first = new PdfFile("Mieter4.pdf", new byte[] {1});
    var second = new PdfFile("MIETER4.pdf", new byte[] {2});
    assertThatIllegalArgumentException()
        .isThrownBy(() -> renderer.zip(List.of(first, second)))
        .withMessage("Duplicate file name");
  }

  /** 1 × 1 pixel PNG. */
  private static final String PIXEL =
      "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

  private static Map<String, Object> letter() {
    Map<String, Object> model = new HashMap<>();
    model.put("subject", "Betriebskostenabrechnung 2025 – Fachinformatikerstraße 31, EG_R");
    model.put("sender", "Hausverwaltung Muster · Musterweg 1 · 42651 Solingen");
    model.put(
        "recipient", List.of("Herr Jörg Müßig", "Fachinformatikerstraße 31", "42651 Solingen"));
    model.put("date", LocalDate.of(2026, 12, 3));
    model.put("salutation", "Sehr geehrter Herr Müßig,");
    model.put("amount", new BigDecimal("348.88"));
    model.put("image", null);
    model.put("rows", 60);
    model.put("content", null);
    return model;
  }

  private static SpringTemplateEngine templateEngine() {
    var resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix("templates/");
    resolver.setSuffix(".html");
    resolver.setCharacterEncoding("UTF-8");
    var engine = new SpringTemplateEngine();
    engine.setTemplateResolver(resolver);
    return engine;
  }

  private static void assertPdfA(byte[] pdf) throws Exception {
    VeraGreenfieldFoundryProvider.initialise();
    try (var parser =
            Foundries.defaultInstance()
                .createParser(new ByteArrayInputStream(pdf), PDFAFlavour.PDFA_2_B);
        var validator = Foundries.defaultInstance().createValidator(PDFAFlavour.PDFA_2_B, false)) {
      var result = validator.validate(parser);
      assertThat(result.getTestAssertions()).extracting(a -> a.getMessage()).isEmpty();
      assertThat(result.getTotalAssertions()).isPositive();
      assertThat(result.isCompliant()).isTrue();
    }
  }

  private static String textOf(PDDocument document, int page) throws IOException {
    var stripper = new PDFTextStripper();
    stripper.setStartPage(page);
    stripper.setEndPage(page);
    return stripper.getText(document);
  }

  private record Position(double left, double right, double baseline) {}

  /** Position in mm from the top left corner of page 1 of the line that starts with the text. */
  private static Position positionOf(PDDocument document, String text) throws IOException {
    List<Position> found = new ArrayList<>();
    var stripper =
        new PDFTextStripper() {
          @Override
          protected void writeString(String line, List<TextPosition> positions) {
            int index = line.indexOf(text);
            if (index >= 0) {
              TextPosition first = positions.get(index);
              TextPosition last = positions.get(index + text.length() - 1);
              found.add(
                  new Position(
                      first.getXDirAdj() / POINTS_PER_MM,
                      (last.getXDirAdj() + last.getWidthDirAdj()) / POINTS_PER_MM,
                      first.getYDirAdj() / POINTS_PER_MM));
            }
          }
        };
    stripper.setSortByPosition(true);
    stripper.setEndPage(1);
    stripper.getText(document);
    assertThat(found).as(text).isNotEmpty();
    return found.getLast();
  }

  @Test
  @DisplayName("F-44: a report has the report frame and its title")
  void rendersReport() throws IOException {
    byte[] pdf = renderer.render("test/pdf-report", Map.of());
    try (PDDocument document = Loader.loadPDF(pdf)) {
      assertThat(new PDFTextStripper().getText(document))
          .contains("Prüfbericht 2025")
          .contains("Alle Kontrollsummen stimmen überein.");
    }
  }
}
