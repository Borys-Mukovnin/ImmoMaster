package de.immomaster.admin.internal.user;

import de.immomaster.common.error.BusinessException;
import java.nio.charset.StandardCharsets;

/**
 * The one password rule of the application (F-80, spec 3.7): at least 12 characters, and at most 72
 * bytes in UTF-8, because BCrypt ignores everything after the 72nd byte (and Spring's encoder
 * rejects longer input). Checked on the server for every password that is set.
 */
public final class PasswordPolicy {

  /** F-80: minimum number of characters. */
  public static final int MIN_LENGTH = 12;

  /** BCrypt only uses the first 72 bytes of a password. */
  public static final int MAX_BYTES = 72;

  private PasswordPolicy() {}

  /**
   * Returns the German reason why a password violates the policy.
   *
   * @param password the password, may be null
   * @return the message, or null if the password is fine
   */
  public static String violation(String password) {
    if (password == null || password.codePointCount(0, password.length()) < MIN_LENGTH) {
      return "Das Passwort muss mindestens " + MIN_LENGTH + " Zeichen lang sein.";
    }
    if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
      return "Das Passwort ist zu lang (höchstens "
          + MAX_BYTES
          + " Byte, z. B. 72 Buchstaben ohne Umlaute).";
    }
    return null;
  }

  /**
   * Checks a password against the policy.
   *
   * @param password the password
   * @throws BusinessException with a German message if it is too short or too long
   */
  public static void check(String password) {
    String violation = violation(password);
    if (violation != null) {
      throw new BusinessException(violation);
    }
  }
}
