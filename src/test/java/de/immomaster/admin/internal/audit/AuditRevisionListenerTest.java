package de.immomaster.admin.internal.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class AuditRevisionListenerTest {

  private final AuditRevisionListener listener = new AuditRevisionListener();

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("F-81: revision stores the login of the authenticated user")
  void storesAuthenticatedUser() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                "clerk1", null, List.of(new SimpleGrantedAuthority("ROLE_CLERK"))));

    assertThat(newRevision().getUsername()).isEqualTo("clerk1");
  }

  @Test
  @DisplayName("F-81: revision without authentication is attributed to system")
  void storesSystemWithoutAuthentication() {
    assertThat(newRevision().getUsername()).isEqualTo(AuditRevision.SYSTEM_USER);
  }

  @Test
  @DisplayName("F-81: anonymous user is attributed to system, not to 'anonymousUser'")
  void storesSystemForAnonymousUser() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

    assertThat(newRevision().getUsername()).isEqualTo(AuditRevision.SYSTEM_USER);
  }

  @Test
  @DisplayName("F-81: unauthenticated token is attributed to system")
  void storesSystemForUnauthenticatedToken() {
    SecurityContextHolder.getContext()
        .setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated("mallory", "x"));

    assertThat(newRevision().getUsername()).isEqualTo(AuditRevision.SYSTEM_USER);
  }

  private AuditRevision newRevision() {
    AuditRevision revision = new AuditRevision();
    listener.newRevision(revision);
    return revision;
  }
}
