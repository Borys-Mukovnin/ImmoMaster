package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads accounts from {@code app_user}; inactive accounts are disabled, locked ones locked (F-80).
 */
@Service
class AppUserDetailsService implements UserDetailsService {

  private final AppUserRepository users;

  AppUserDetailsService(AppUserRepository users) {
    this.users = users;
  }

  @Override
  @Transactional(readOnly = true)
  public UserDetails loadUserByUsername(String login) {
    AppUser user =
        users.findByLogin(login).orElseThrow(() -> new UsernameNotFoundException("Unknown login"));
    return User.withUsername(user.getLogin())
        .password(user.getPasswordHash())
        .authorities(user.getRole().authority())
        .disabled(!user.isActive())
        .accountLocked(user.isLocked())
        .build();
  }
}
