package de.immomaster.document.internal;

import com.openhtmltopdf.extend.FSSupplier;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder.PdfAConformance;
import de.immomaster.document.PdfFile;
import de.immomaster.document.PdfRenderer;
import de.immomaster.document.PdfRenderingException;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

/** Thymeleaf → HTML → OpenHTMLtoPDF → PDF/A-2b (spec 2.1.2, S-03). */
@Component
class HtmlToPdfRenderer implements PdfRenderer {

  /** Font family used by {@code templates/document/styles.html}. */
  private static final String FONT_FAMILY = "Liberation Sans";

  private static final int REGULAR = 400;
  private static final int BOLD = 700;

  private final ITemplateEngine templates;
  private final byte[] regularFont = read("document/fonts/LiberationSans-Regular.ttf");
  private final byte[] boldFont = read("document/fonts/LiberationSans-Bold.ttf");

  /** PDF/A needs the colour space of the document; everything is sRGB like on screen. */
  private final byte[] colorProfile = ICC_Profile.getInstance(ColorSpace.CS_sRGB).getData();

  HtmlToPdfRenderer(ITemplateEngine templates) {
    this.templates = templates;
  }

  @Override
  public byte[] render(String templateName, Map<String, Object> model) {
    try {
      String html = templates.process(templateName, new Context(Locale.GERMANY, model));
      return toPdf(html);
    } catch (IOException | RuntimeException e) {
      // The cause may quote template data (names, amounts), so the message only has the template.
      throw new PdfRenderingException("PDF could not be created from " + templateName, e);
    }
  }

  @Override
  public byte[] zip(List<PdfFile> files) {
    if (files.isEmpty()) {
      throw new IllegalArgumentException("No documents to pack");
    }
    Set<String> names = new HashSet<>();
    for (PdfFile file : files) {
      // Windows does not distinguish upper and lower case when it unpacks the archive.
      if (!names.add(file.fileName().toLowerCase(Locale.ROOT))) {
        throw new IllegalArgumentException("Duplicate file name: " + file.fileName());
      }
    }
    var bytes = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(bytes)) {
      for (PdfFile file : files) {
        zip.putNextEntry(new ZipEntry(file.fileName()));
        zip.write(file.content());
        zip.closeEntry();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return bytes.toByteArray();
  }

  private byte[] toPdf(String html) throws IOException {
    var pdf = new ByteArrayOutputStream();
    new PdfRendererBuilder()
        .usePdfAConformance(PdfAConformance.PDFA_2_B)
        .useColorProfile(colorProfile)
        .useFont(stream(regularFont), FONT_FAMILY, REGULAR, FontStyle.NORMAL, true)
        .useFont(stream(boldFont), FONT_FAMILY, BOLD, FontStyle.NORMAL, true)
        // Documents are self-contained: nothing is loaded from the network or the file system.
        .useUriResolver((baseUri, uri) -> uri != null && uri.startsWith("data:") ? uri : null)
        .withProducer("ImmoMaster")
        .withW3cDocument(new W3CDom().fromJsoup(Jsoup.parse(html)), null)
        .toStream(pdf)
        .run();
    return pdf.toByteArray();
  }

  private static FSSupplier<InputStream> stream(byte[] font) {
    return () -> new ByteArrayInputStream(font);
  }

  private static byte[] read(String path) {
    try {
      return new ClassPathResource(path).getContentAsByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
