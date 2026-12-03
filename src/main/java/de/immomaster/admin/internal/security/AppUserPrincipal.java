package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.common.security.NamedPrincipal;
import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Logged-in account, with the display name for the page header (spec 3.5). */
class AppUserPrincipal extends User implements NamedPrincipal {

  private static final long serialVersionUID = 1L;

  private final String displayName;

  AppUserPrincipal(AppUser user) {
    super(
        user.getLogin(),
        user.getPasswordHash(),
        user.isActive(),
        true,
        true,
        !user.isLocked(),
        List.of(new SimpleGrantedAuthority(user.getRole().authority())));
    String name = user.getDisplayName();
    this.displayName = name == null || name.isBlank() ? user.getLogin() : name;
  }

  @Override
  public String displayName() {
    return displayName;
  }
}
