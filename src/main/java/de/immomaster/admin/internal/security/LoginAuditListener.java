package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.audit.AuditLogWriter;
import de.immomaster.common.audit.AuditEvent;
import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.AuthenticationFailureDisabledEvent;
import org.springframework.security.authentication.event.AuthenticationFailureLockedEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.stereotype.Component;

/**
 * F-81: records logins and logouts in the audit log. The attempted login is passed as actor only to
 * find the account; for unknown logins no account is linked and the text is not stored, so a
 * password typed into the user name field never ends up in the log.
 */
@Component
class LoginAuditListener {

  static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
  static final String LOGIN_FAILURE = "LOGIN_FAILURE";
  static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
  static final String LOGOUT = "LOGOUT";

  private final AuditLogWriter audit;
  private final Clock clock;

  @Autowired
  LoginAuditListener(AuditLogWriter audit) {
    this(audit, Clock.systemDefaultZone());
  }

  LoginAuditListener(AuditLogWriter audit, Clock clock) {
    this.audit = audit;
    this.clock = clock;
  }

  @EventListener
  void onSuccess(AuthenticationSuccessEvent event) {
    record(LOGIN_SUCCESS, event.getAuthentication().getName(), Map.of());
  }

  @EventListener
  void onFailure(AbstractAuthenticationFailureEvent event) {
    record(LOGIN_FAILURE, event.getAuthentication().getName(), Map.of("reason", reason(event)));
  }

  @EventListener
  void onLogout(LogoutSuccessEvent event) {
    record(LOGOUT, event.getAuthentication().getName(), Map.of());
  }

  private void record(String action, String login, Map<String, String> details) {
    audit.recordQuietly(new AuditEvent(action, null, null, login, clock.instant(), details));
  }

  private static String reason(AbstractAuthenticationFailureEvent event) {
    return switch (event) {
      case AuthenticationFailureBadCredentialsEvent e -> "BAD_CREDENTIALS";
      case AuthenticationFailureLockedEvent e -> "LOCKED";
      case AuthenticationFailureDisabledEvent e -> "DISABLED";
      default -> "OTHER";
    };
  }
}
