package de.immomaster.admin.internal;

import de.immomaster.common.security.Role;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence for {@link AppUser}. */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

  Optional<AppUser> findByLogin(String login);

  /** True if a login exists regardless of case, so "Admin" and "admin" cannot both be created. */
  boolean existsByLoginIgnoreCase(String login);

  /** Number of administrators that can log in (active and not locked). */
  long countByRoleAndActiveTrueAndLockedAtIsNull(Role role);

  /** All accounts ordered by login, for the user list. */
  List<AppUser> findAllByOrderByLoginAsc();

  /**
   * All accounts of a role, locked for update: serializes concurrent changes that could remove the
   * last usable administrator (F-80).
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  List<AppUser> findAllByRole(Role role);

  /** True if at least one administrator can still log in (active and not locked). */
  boolean existsByRoleAndActiveTrueAndLockedAtIsNull(Role role);

  /**
   * F-80: counts a failed login atomically in the database (no read-modify-write, no optimistic
   * lock), so parallel requests cannot bypass the lock. The row stays locked until the transaction
   * ends, so a following {@link #lockIfLimitReached} in the same transaction sees this count.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE app_user SET failed_login_attempts = failed_login_attempts + 1"
              + " WHERE login = :login",
      nativeQuery = true)
  int registerFailedLogin(@Param("login") String login);

  /**
   * F-80: locks the account once it has reached {@code max} failed logins. Returns 1 only for the
   * call that actually locks it (F-81: exactly one {@code ACCOUNT_LOCKED} entry), 0 otherwise.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE app_user SET locked_at = :now"
              + " WHERE login = :login AND failed_login_attempts >= :max AND locked_at IS NULL",
      nativeQuery = true)
  int lockIfLimitReached(
      @Param("login") String login, @Param("max") int max, @Param("now") Instant now);

  /** Resets the failure counter after a successful login. */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE app_user SET failed_login_attempts = 0"
              + " WHERE login = :login AND failed_login_attempts <> 0",
      nativeQuery = true)
  int resetFailedLogins(@Param("login") String login);
}
