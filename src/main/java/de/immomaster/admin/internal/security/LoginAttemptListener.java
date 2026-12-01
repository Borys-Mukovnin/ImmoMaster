package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.audit.AuditEvent;
import java.time.Clock;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-80: counts failed logins per account and locks it after five in a row; a successful login
 * resets the counter. Counting is a single atomic UPDATE, so concurrent attempts are all counted;
 * the attempt that locks the account is recorded as {@code ACCOUNT_LOCKED} (F-81). Unlocking is an
 * admin action (user management, follow-up issue).
 */
@Component
class LoginAttemptListener {

  private static final Logger log = LoggerFactory.getLogger(LoginAttemptListener.class);

  private final AppUserRepository users;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Autowired
  LoginAttemptListener(AppUserRepository users, ApplicationEventPublisher events) {
    this(users, events, Clock.systemDefaultZone());
  }

  LoginAttemptListener(AppUserRepository users, ApplicationEventPublisher events, Clock clock) {
    this.users = users;
    this.events = events;
    this.clock = clock;
  }

  @EventListener
  @Transactional
  public void onFailure(AuthenticationFailureBadCredentialsEvent event) {
    String login = event.getAuthentication().getName();
    try {
      users.registerFailedLogin(login);
      if (users.lockIfLimitReached(login, AppUser.MAX_FAILED_LOGIN_ATTEMPTS, clock.instant())
          == 1) {
        // Published, not written directly: the audit listener stores it after this transaction
        // commits, so it is logged exactly when the lock is, and can never undo the lock.
        events.publishEvent(
            new AuditEvent(
                LoginAuditListener.ACCOUNT_LOCKED, null, null, login, clock.instant(), Map.of()));
      }
    } catch (RuntimeException e) {
      // Never turn a failed login into a 500; the login itself has already been rejected.
      // No login in the message: it may be a password typed into the user name field.
      log.error("Could not count failed login", e);
    }
  }

  @EventListener
  @Transactional
  public void onSuccess(AuthenticationSuccessEvent event) {
    String login = event.getAuthentication().getName();
    try {
      users.resetFailedLogins(login);
    } catch (RuntimeException e) {
      log.error("Could not reset failed logins", e);
    }
  }
}
