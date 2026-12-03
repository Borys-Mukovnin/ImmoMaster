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
 * renamed to its final name, and the folder is forced to disk too. Every file gets a new random
 * name, so a stored letter is never overwritten; the rename also refuses to replace a file where
 * the file system checks that. A failed write deletes its temporary file. So a path stored by a
 * caller points to a complete PDF that never changes.
 */
@Component
class FileSystemPdfStore implements PdfStore {

  private static final Pattern AREA = Pattern.compile("[a-z][a-z0-9-]{0,39}");
  private static final Pattern FILE_NAME =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.pdf");
  private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.US_ASCII);

  private final Path root;

  FileSystemPdfStore(@Value("${immomaster.document.storage-root:pdf-storage}") String root) {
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
      // Without REPLACE_EXISTING (F-46). The new name is random, so this is a second safeguard.
      Files.move(temp, target);
      temp = null;
      forceFolder(folder);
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

  /** Makes the new directory entry survive a crash, where the file system allows it. */
  private static void forceFolder(Path folder) {
    try (FileChannel channel = FileChannel.open(folder, StandardOpenOption.READ)) {
      channel.force(true);
    } catch (IOException e) {
      // Windows can't open a folder like this; NTFS keeps the rename in its journal anyway.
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
    // Only files written by save, not temporary files or anything else under the root.
    if (!FILE_NAME.matcher(file.getFileName().toString()).matches()) {
      throw new IllegalArgumentException("path is not a path returned by PdfStore.save");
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
      // A ".saving-*.tmp" file is left; load never returns it.
    }
  }
}
