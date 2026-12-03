package de.immomaster.masterdata.internal;

import de.immomaster.common.security.Role;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Who may see IBANs in clear text (3.3.1): ADMIN and CLERK. */
final class IbanPermission {

  private static final Set<String> AUTHORITIES =
      Set.of(Role.ADMIN.authority(), Role.CLERK.authority());

  private IbanPermission() {}

  /** Whether the current user may; {@code false} without a login. */
  static boolean granted() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(a -> AUTHORITIES.contains(a.getAuthority()));
  }
}
