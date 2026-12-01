package de.immomaster.common.iban;

import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * IBAN helpers: normalization, check-digit validation (ISO 13616, mod 97) and masking for users
 * without permission to see bank data (role MANAGEMENT, spec 3.3.1).
 */
public final class Iban {

  private static final Pattern FORMAT = Pattern.compile("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}");
  private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);
  private static final int VISIBLE_CHARS = 4;

  private Iban() {}

  /**
   * Removes spaces and converts to upper case, e.g. {@code "de89 3704 ..."} → {@code
   * "DE893704..."}.
   *
   * @param iban the raw input, may be null
   * @return the normalized IBAN, or null for null input
   */
  public static String normalize(String iban) {
    return iban == null ? null : iban.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
  }

  /**
   * Checks format and check digits of an IBAN (spaces and lower case are accepted).
   *
   * @param iban the IBAN, may be null
   * @return true if the IBAN is syntactically valid and its check digits are correct
   */
  public static boolean isValid(String iban) {
    String normalized = normalize(iban);
    if (normalized == null || !FORMAT.matcher(normalized).matches()) {
      return false;
    }
    String rearranged = normalized.substring(4) + normalized.substring(0, 4);
    StringBuilder digits = new StringBuilder(rearranged.length() * 2);
    for (char c : rearranged.toCharArray()) {
      digits.append(Character.getNumericValue(c));
    }
    return new BigInteger(digits.toString()).mod(NINETY_SEVEN).intValue() == 1;
  }

  /**
   * Formats an IBAN in groups of four, e.g. {@code "DE89 3704 0044 0532 0130 00"}.
   *
   * @param iban the IBAN, may be null
   * @return the grouped IBAN, or null for null input
   */
  public static String format(String iban) {
    String normalized = normalize(iban);
    return normalized == null ? null : group(normalized);
  }

  /**
   * Masks all but the first and last four characters, e.g. {@code "DE89 **** **** **** **30 00"}.
   *
   * @param iban the IBAN, may be null
   * @return the masked, grouped IBAN, or null for null input
   */
  public static String mask(String iban) {
    String normalized = normalize(iban);
    if (normalized == null) {
      return null;
    }
    if (normalized.length() <= 2 * VISIBLE_CHARS) {
      return group("*".repeat(normalized.length()));
    }
    String hidden = "*".repeat(normalized.length() - 2 * VISIBLE_CHARS);
    return group(
        normalized.substring(0, VISIBLE_CHARS)
            + hidden
            + normalized.substring(normalized.length() - VISIBLE_CHARS));
  }

  private static String group(String value) {
    return value.replaceAll("(.{4})(?!$)", "$1 ");
  }
}
