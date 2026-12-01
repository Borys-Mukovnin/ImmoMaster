package de.immomaster.admin.internal.audit;

import org.hibernate.envers.RevisionListener;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Fills {@link AuditRevision#getUsername()} from the Spring Security context (F-81). Envers
 * instantiates this class itself, so it reads the static context holder instead of using injection;
 * that holder is thread-bound, which matches the thread that flushes the revision. Changes made in
 * asynchronous listeners (e.g. {@code @ApplicationModuleListener}) run on another thread without
 * the caller's context and are therefore recorded as {@code system}.
 */
public class AuditRevisionListener implements RevisionListener {

  @Override
  public void newRevision(Object revisionEntity) {
    ((AuditRevision) revisionEntity).setUsername(currentUsername());
  }

  static String currentUsername() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken
        || authentication.getName() == null
        || authentication.getName().isBlank()) {
      return AuditRevision.SYSTEM_USER;
    }
    return authentication.getName();
  }
}
