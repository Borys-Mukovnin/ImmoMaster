package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUserRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-80: counts failed logins per account and locks it after five in a row; a successful login
 * resets the counter. Unlocking is an admin action (user management, follow-up issue).
 */
@Component
class LoginAttemptListener {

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
    Instant now = clock.instant();
    users.findByLogin(login).ifPresent(user -> user.registerFailedLogin(now));
  }

  @EventListener
  @Transactional
  public void onSuccess(AuthenticationSuccessEvent event) {
    String login = event.getAuthentication().getName();
    Instant now = clock.instant();
    users.findByLogin(login).ifPresent(user -> user.registerSuccessfulLogin(now));
  }
}
