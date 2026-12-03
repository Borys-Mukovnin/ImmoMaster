package de.immomaster.document.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.document.PdfNotFoundException;
import de.immomaster.document.PdfStorageException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileSystemPdfStoreTest {

  private static final byte[] LETTER = pdf("Schreiben Version 1");
  private static final String STORED_NAME = "0f8e5d3a-1b2c-4d5e-8f90-a1b2c3d4e5f6.pdf";
  private static final String UUID_PDF =
      "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf";

  @TempDir Path temp;
  private Path root;
  private FileSystemPdfStore store;

  @BeforeEach
  void setUp() {
    root = temp.resolve("pdf-storage");
    store = new FileSystemPdfStore(root.toString());
  }

  @Test
  @DisplayName("F-45: save returns a relative path in the volume and load returns the same bytes")
  void saveAndLoad() {
    String path = store.save("settlement", LETTER, 12, 34);

    assertThat(path).matches("settlement/12/34/" + UUID_PDF);
    assertThat(root.resolve(path)).isRegularFile().hasBinaryContent(LETTER);
    assertThat(store.load(path)).isEqualTo(LETTER);
  }

  @Test
  @DisplayName("F-46: a new version gets its own path and the stored letter is never overwritten")
  void neverOverwrites() {
    String first = store.save("settlement", LETTER, 12, 34);
    byte[] second = pdf("Schreiben Version 2");
    String secondPath = store.save("settlement", second, 12, 34);
    String samePdfAgain = store.save("settlement", LETTER, 12, 34);

    assertThat(List.of(first, secondPath, samePdfAgain)).doesNotHaveDuplicates();
    assertThat(store.load(first)).isEqualTo(LETTER);
    assertThat(store.load(secondPath)).isEqualTo(second);
  }

  @Test
  @DisplayName("3.7/T-24: paths hold the area and IDs only, so no name survives an anonymization")
  void pathsHoldIdsOnly() {
    assertThat(store.save("settlement-letter", LETTER, 7))
        .matches("settlement-letter/7/" + UUID_PDF);

    for (String area :
        List.of("Mieter11", "mieter 11", "müller", "../settlement", "a/b", "", "-x")) {
      assertThatThrownBy(() -> store.save(area, LETTER, 1))
          .as(area)
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> store.save(null, LETTER, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.save("settlement", LETTER))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.save("settlement", LETTER, 12, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.save("settlement", LETTER, -3))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-45: only PDF content is stored")
  void rejectsNonPdf() {
    for (byte[] content :
        List.of(new byte[0], "%PDF".getBytes(StandardCharsets.US_ASCII), "<html>".getBytes())) {
      assertThatThrownBy(() -> store.save("settlement", content, 1))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> store.save("settlement", null, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(root).doesNotExist();
  }

  @Test
  @DisplayName("F-45: a path outside the storage root is rejected")
  void rejectsPathsOutsideRoot() throws IOException {
    Path secret = Files.writeString(temp.resolve("secret.pdf"), "%PDF-geheim");
    store.save("settlement", LETTER, 1);

    for (String path :
        List.of(
            "../secret.pdf",
            "settlement/../../secret.pdf",
            secret.toAbsolutePath().toString(),
            ".",
            "",
            "  ")) {
      assertThatThrownBy(() -> store.load(path))
          .as(path)
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> store.load(null)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-45: load only returns files written by save, not temporary or other files")
  void loadsStoredFilesOnly() throws IOException {
    Path folder = Files.createDirectories(root.resolve("settlement/1"));
    Files.write(folder.resolve(".saving-123.tmp"), LETTER);
    Files.write(folder.resolve("notes.pdf"), LETTER);

    for (String path : List.of("settlement/1/.saving-123.tmp", "settlement/1/notes.pdf")) {
      assertThatThrownBy(() -> store.load(path))
          .as(path)
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  @DisplayName("F-45: a symbolic link inside the volume must not lead out of it")
  void rejectsLinkOutOfRoot() throws IOException {
    Path outside = Files.createDirectories(temp.resolve("outside"));
    Files.write(outside.resolve(STORED_NAME), LETTER);
    Files.createDirectories(root);
    try {
      Files.createSymbolicLink(root.resolve("link"), outside);
    } catch (IOException | UnsupportedOperationException e) {
      Assumptions.abort("symbolic links are not allowed here: " + e.getMessage());
    }

    assertThatThrownBy(() -> store.load("link/" + STORED_NAME))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-45: a missing file or a folder gives PdfNotFoundException with the path")
  void missingFile() throws IOException {
    String path = store.save("settlement", LETTER, 12, 34);

    assertThatThrownBy(() -> store.load("settlement/12/34/" + STORED_NAME))
        .isInstanceOf(PdfNotFoundException.class)
        .hasMessageContaining("settlement/12/34/" + STORED_NAME);
    Files.createDirectories(root.resolve("settlement/12/35/" + STORED_NAME));
    assertThatThrownBy(() -> store.load("settlement/12/35/" + STORED_NAME))
        .isInstanceOf(PdfNotFoundException.class);
    assertThatThrownBy(() -> new FileSystemPdfStore(temp.resolve("empty").toString()).load(path))
        .isInstanceOf(PdfNotFoundException.class);
  }

  @Test
  @DisplayName("F-45: a failed write leaves no partial file behind")
  void failedWriteLeavesNothing() throws IOException {
    FileSystemPdfStore failing =
        new FileSystemPdfStore(root.toString()) {
          @Override
          void write(FileChannel channel, byte[] content) throws IOException {
            channel.write(ByteBuffer.wrap(content, 0, content.length / 2));
            throw new IOException("disk full");
          }
        };

    assertThatThrownBy(() -> failing.save("settlement", LETTER, 12, 34))
        .isInstanceOf(PdfStorageException.class)
        .hasRootCauseMessage("disk full");
    try (Stream<Path> files = Files.walk(root)) {
      assertThat(files.filter(Files::isRegularFile)).isEmpty();
    }
  }

  private static byte[] pdf(String text) {
    return ("%PDF-1.7\n" + text + "\n%%EOF").getBytes(StandardCharsets.US_ASCII);
  }
}
