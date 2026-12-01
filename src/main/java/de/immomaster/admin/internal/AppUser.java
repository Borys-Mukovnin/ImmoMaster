package de.immomaster.admin.internal;

import de.immomaster.common.security.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;

/** Personal user account (F-80, E-13). Table {@code app_user} from the baseline schema (B-4). */
@Entity
@Table(name = "app_user")
public class AppUser {

  /** F-80: the account is locked after this many consecutive failed logins. */
  public static final int MAX_FAILED_LOGIN_ATTEMPTS = 5;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 100)
  private String login;

  @Column(name = "password_hash", nullable = false, length = 100)
  private String passwordHash;

  @Column(name = "display_name", length = 200)
  private String displayName;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private Role role;

  @Column(nullable = false)
  private boolean active = true;

  @Column(name = "failed_login_attempts", nullable = false)
  private int failedLoginAttempts;

  @Column(name = "locked_at")
  private Instant lockedAt;

  @Column(name = "deactivated_on")
  private LocalDate deactivatedOn;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "created_by", length = 100)
  private String createdBy;

  @Column(name = "modified_at")
  private Instant modifiedAt;

  @Column(name = "modified_by", length = 100)
  private String modifiedBy;

  @Version private long version;

  protected AppUser() {}

  public AppUser(
      String login, String passwordHash, String displayName, Role role, String createdBy) {
    this.login = login;
    this.passwordHash = passwordHash;
    this.displayName = displayName;
    this.role = role;
    this.createdBy = createdBy;
  }

  /**
   * Recovery for the configured initial administrator: new password, unlocked, active, role ADMIN.
   * Used on startup when no usable administrator exists any more.
   */
  public void restoreAsInitialAdmin(String newPasswordHash, Instant now) {
    passwordHash = newPasswordHash;
    role = Role.ADMIN;
    active = true;
    failedLoginAttempts = 0;
    lockedAt = null;
    modifiedAt = now;
    modifiedBy = "system";
  }

  public boolean isLocked() {
    return lockedAt != null;
  }

  public Long getId() {
    return id;
  }

  public String getLogin() {
    return login;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public String getDisplayName() {
    return displayName;
  }

  public Role getRole() {
    return role;
  }

  public boolean isActive() {
    return active;
  }

  public int getFailedLoginAttempts() {
    return failedLoginAttempts;
  }

  public Instant getLockedAt() {
    return lockedAt;
  }
}
