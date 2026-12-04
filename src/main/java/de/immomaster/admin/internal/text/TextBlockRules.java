package de.immomaster.admin.internal.text;

import de.immomaster.common.error.BusinessException;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * Validation of letter texts (F-84). The allowed placeholders of a block are those named in its
 * description, which the migration seeds together with the text and nobody can edit.
 */
final class TextBlockRules {

  static final int MAX_LENGTH = 4000;

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{[^{}]*}");

  private TextBlockRules() {}

  /** The placeholders named in a description, e.g. <code>{Jahr}</code>, in order. */
  static List<String> placeholders(String description) {
    return description == null
        ? List.of()
        : PLACEHOLDER.matcher(description).results().map(MatchResult::group).distinct().toList();
  }

  /**
   * Checks a text and returns it with line feeds as line breaks.
   *
   * @param content the text
   * @param allowed the allowed placeholders with braces
   * @return the text to store
   * @throws BusinessException with a German message if the text is empty, too long or contains an
   *     unknown placeholder, a single brace or a control character
   */
  static String normalize(String content, List<String> allowed) {
    String clean = content == null ? "" : content.replace("\r\n", "\n").replace('\r', '\n').strip();
    if (clean.isEmpty()) {
      throw new BusinessException("Bitte einen Text angeben.");
    }
    if (clean.length() > MAX_LENGTH) {
      throw new BusinessException("Der Text darf höchstens " + MAX_LENGTH + " Zeichen lang sein.");
    }
    // not allowed in XML, so the letter could not be created any more
    if (clean.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
      throw new BusinessException("Der Text enthält ein nicht erlaubtes Steuerzeichen.");
    }
    List<String> unknown =
        PLACEHOLDER
            .matcher(clean)
            .results()
            .map(MatchResult::group)
            .filter(placeholder -> !allowed.contains(placeholder))
            .distinct()
            .toList();
    if (!unknown.isEmpty()) {
      throw new BusinessException(
          "Unbekannter Platzhalter: " + String.join(", ", unknown) + ". " + allowedText(allowed));
    }
    String rest = PLACEHOLDER.matcher(clean).replaceAll("");
    if (rest.contains("{") || rest.contains("}")) {
      throw new BusinessException(
          "Eine geschweifte Klammer ist nicht geschlossen oder zu viel. " + allowedText(allowed));
    }
    return clean;
  }

  private static String allowedText(List<String> allowed) {
    return allowed.isEmpty()
        ? "In diesem Text sind keine Platzhalter möglich."
        : "Erlaubt sind: " + String.join(", ", allowed) + ".";
  }
}
