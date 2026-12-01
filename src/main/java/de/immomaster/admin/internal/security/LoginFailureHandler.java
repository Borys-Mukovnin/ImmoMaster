package de.immomaster.admin.internal.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;

/**
 * Sends locked accounts to a distinct message, everything else to the generic error (no user
 * enumeration).
 */
class LoginFailureHandler extends SimpleUrlAuthenticationFailureHandler {

  @Override
  public void onAuthenticationFailure(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
      throws IOException {
    String target = exception instanceof LockedException ? "/login?locked" : "/login?error";
    getRedirectStrategy().sendRedirect(request, response, target);
  }
}
