package de.immomaster.admin.internal;

import de.immomaster.common.security.Role;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence for {@link AppUser}. */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

  Optional<AppUser> findByLogin(String login);

  /** True if at least one administrator can still log in (active and not locked). */
  boolean existsByRoleAndActiveTrueAndLockedAtIsNull(Role role);

  /**
   * F-80: counts a failed login atomically in the database (no read-modify-write, no optimistic
   * lock), so parallel requests cannot bypass the lock. Locks the account at {@code max}.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      value =
          "UPDATE app_user SET failed_login_attempts = failed_login_attempts + 1,"
              + " locked_at = CASE WHEN failed_login_attempts + 1 >= :max AND locked_at IS NULL"
              + " THEN :now ELSE locked_at END"
              + " WHERE login = :login",
      nativeQuery = true)
  int registerFailedLogin(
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
