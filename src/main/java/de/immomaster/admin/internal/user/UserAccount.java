package de.immomaster.admin.internal.user;

import de.immomaster.common.security.Role;
import java.time.LocalDate;

/**
 * A user account for the user management pages (F-80). Never contains the password hash.
 *
 * @param id the account ID
 * @param login the login
 * @param displayName the display name, may be null
 * @param role the role (E-13)
 * @param status active, locked or deactivated
 * @param deactivatedOn the deactivation date, null if active
 * @param version the optimistic-lock version, to send back when changing (F-85)
 */
public record UserAccount(
    long id,
    String login,
    String displayName,
    Role role,
    UserStatus status,
    LocalDate deactivatedOn,
    long version) {

  /** Status of an account as shown in the list. */
  public enum UserStatus {
    /** Can log in. */
    ACTIVE("aktiv"),
    /** Locked after 5 failed logins; an administrator unlocks it. */
    LOCKED("gesperrt"),
    /** Deactivated; deleted 12 months later by the retention purge (3.7). */
    DEACTIVATED("deaktiviert");

    private final String label;

    UserStatus(String label) {
      this.label = label;
    }

    /**
     * Returns the German label.
     *
     * @return e.g. "gesperrt"
     */
    public String label() {
      return label;
    }
  }
}
