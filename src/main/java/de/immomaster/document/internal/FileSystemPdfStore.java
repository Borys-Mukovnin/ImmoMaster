package de.immomaster.document.internal;

import de.immomaster.document.PdfNotFoundException;
import de.immomaster.document.PdfStorageException;
import de.immomaster.document.PdfStore;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * {@link PdfStore} on the file system: the PDF volume, {@code /app/pdf-storage} in the container.
 *
 * <p>A file is first written to a temporary file in its target folder and forced to disk, then
 * renamed to its final name. The rename never replaces an existing file, and a failed write leaves
 * no file behind. So a path stored by a caller always points to a complete PDF that never changes.
 */
@Component
class FileSystemPdfStore implements PdfStore {

  private static final Pattern AREA = Pattern.compile("[a-z][a-z0-9-]{0,39}");
  private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);

  private final Path root;

  FileSystemPdfStore(@Value("${immomaster.document.storage-root}") String root) {
    this.root = Path.of(root).toAbsolutePath().normalize();
  }

  @Override
  public String save(String area, byte[] content, long... ids) {
    if (area == null || !AREA.matcher(area).matches()) {
      throw new IllegalArgumentException(
          "area must be 1 to 40 lower case letters, digits or hyphens, starting with a letter");
    }
    if (ids == null || ids.length == 0 || Arrays.stream(ids).anyMatch(id -> id <= 0)) {
      throw new IllegalArgumentException("ids must be at least one positive ID");
    }
    if (content == null
        || content.length < PDF_HEADER.length
        || !Arrays.equals(content, 0, PDF_HEADER.length, PDF_HEADER, 0, PDF_HEADER.length)) {
      throw new IllegalArgumentException("content is not a PDF");
    }

    Path folder = root.resolve(area);
    for (long id : ids) {
      folder = folder.resolve(Long.toString(id));
    }
    Path target = folder.resolve(UUID.randomUUID() + ".pdf");
    Path temp = null;
    try {
      Files.createDirectories(folder);
      temp = Files.createTempFile(folder, ".saving-", ".tmp");
      try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
        write(channel, content);
        channel.force(true);
      }
      // Without REPLACE_EXISTING: fails instead of overwriting a stored letter (F-46).
      Files.move(temp, target);
      temp = null;
    } catch (IOException e) {
      throw new PdfStorageException("PDF could not be stored in " + root.relativize(folder), e);
    } finally {
      deleteQuietly(temp);
    }
    return root.relativize(target).toString().replace('\\', '/');
  }

  @Override
  public byte[] load(String path) {
    Path file = resolve(path);
    try {
      Path real = file.toRealPath();
      // A symbolic link inside the volume must not lead out of it.
      if (!real.startsWith(root.toRealPath())) {
        throw new IllegalArgumentException("path points outside the PDF storage");
      }
      if (!Files.isRegularFile(real)) {
        throw new PdfNotFoundException(path);
      }
      return Files.readAllBytes(real);
    } catch (NoSuchFileException e) {
      throw new PdfNotFoundException(path);
    } catch (IOException e) {
      throw new PdfStorageException("Stored PDF could not be read: " + path, e);
    }
  }

  /** Writes all bytes; a seam for the test of a failed write. */
  void write(FileChannel channel, byte[] content) throws IOException {
    ByteBuffer buffer = ByteBuffer.wrap(content);
    while (buffer.hasRemaining()) {
      channel.write(buffer);
    }
  }

  private Path resolve(String path) {
    if (path == null || path.isBlank()) {
      throw new IllegalArgumentException("path must not be empty");
    }
    Path relative;
    try {
      relative = Path.of(path);
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException("path is not a valid path", e);
    }
    if (relative.isAbsolute() || relative.getRoot() != null) {
      throw new IllegalArgumentException("path must be relative to the PDF storage");
    }
    Path file = root.resolve(relative).normalize();
    if (!file.startsWith(root) || file.equals(root)) {
      throw new IllegalArgumentException("path points outside the PDF storage");
    }
    return file;
  }

  private static void deleteQuietly(Path temp) {
    if (temp == null) {
      return;
    }
    try {
      Files.deleteIfExists(temp);
    } catch (IOException ignored) {
      // Only a hidden ".saving-*.tmp" file is left; it is never returned as a path.
    }
  }
}
