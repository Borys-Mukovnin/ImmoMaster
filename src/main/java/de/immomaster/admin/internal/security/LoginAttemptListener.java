package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-80: counts failed logins per account and locks it after five in a row; a successful login
 * resets the counter. Counting is a single atomic UPDATE, so concurrent attempts are all counted.
 * Unlocking is an admin action (user management, follow-up issue).
 */
@Component
class LoginAttemptListener {

  private static final Logger log = LoggerFactory.getLogger(LoginAttemptListener.class);

  private final AppUserRepository users;
  private final Clock clock;

  @Autowired
  LoginAttemptListener(AppUserRepository users) {
    this(users, Clock.systemDefaultZone());
  }

  LoginAttemptListener(AppUserRepository users, Clock clock) {
    this.users = users;
    this.clock = clock;
  }

  @EventListener
  @Transactional
  public void onFailure(AuthenticationFailureBadCredentialsEvent event) {
    String login = event.getAuthentication().getName();
    try {
      users.registerFailedLogin(login, AppUser.MAX_FAILED_LOGIN_ATTEMPTS, clock.instant());
    } catch (RuntimeException e) {
      // Never turn a failed login into a 500; the login itself has already been rejected.
      log.error("Could not count failed login for '{}'", login, e);
    }
  }

  @EventListener
  @Transactional
  public void onSuccess(AuthenticationSuccessEvent event) {
    String login = event.getAuthentication().getName();
    try {
      users.resetFailedLogins(login);
    } catch (RuntimeException e) {
      log.error("Could not reset failed logins for '{}'", login, e);
    }
  }
}
