package de.immomaster.document;

/**
 * Keeps generated documents, e.g. settlement letters, in the PDF volume (spec 2.1, F-45, F-46).
 *
 * <p>The caller stores the returned path in its own table and loads exactly the sent letter again
 * later. The store chooses the path: it consists of the area, the given IDs and a random file name,
 * never of names of persons, because the files are kept after a tenant was anonymized (3.7). A file
 * is never overwritten: every call of {@link #save} creates a new file, so each version of a letter
 * (F-46) has its own path.
 *
 * <p>{@code save} is not part of a database transaction: call it before the path is persisted. If
 * the transaction then rolls back, an unreferenced file stays in the volume, which is harmless.
 *
 * <p>Who may open a file is decided by the calling module.
 */
public interface PdfStore {

  /**
   * Stores a new PDF.
   *
   * @param area folder of the calling feature, lower case letters, digits and hyphens, e.g. {@code
   *     "settlement"}
   * @param content the PDF bytes, starting with {@code %PDF-}
   * @param ids IDs that group the file, e.g. period and lease ID; positive numbers
   * @return the path relative to the storage root, with {@code /} as separator, e.g. {@code
   *     settlement/12/34/0f8e…c1.pdf}
   * @throws IllegalArgumentException if the area, an ID or the content is invalid
   * @throws PdfStorageException if the file cannot be written; then no PDF is stored
   */
  String save(String area, byte[] content, long... ids);

  /**
   * Loads a stored PDF.
   *
   * @param path a path returned by {@link #save}
   * @return the PDF bytes
   * @throws IllegalArgumentException if the path is empty, absolute or points outside the storage
   *     root
   * @throws PdfNotFoundException if there is no file at the path
   * @throws PdfStorageException if the file cannot be read
   */
  byte[] load(String path);
}
