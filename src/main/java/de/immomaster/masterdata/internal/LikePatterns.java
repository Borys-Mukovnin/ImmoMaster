package de.immomaster.masterdata.internal;

/** LIKE patterns for the searches of this module; the queries declare {@code ESCAPE '\'}. */
final class LikePatterns {

  private LikePatterns() {}

  /** Escapes {@code \}, {@code %} and {@code _}, so the text is matched literally. */
  static String escape(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  /** A pattern that matches any value containing the text. */
  static String containing(String text) {
    return "%" + escape(text) + "%";
  }
}
