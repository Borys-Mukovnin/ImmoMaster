package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.security.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Creates the first administrator from environment variables if no ADMIN account exists (B-6). */
@Component
@EnableConfigurationProperties(InitialAdminProperties.class)
class InitialAdminCreator implements ApplicationRunner {

  /** F-80: password policy, at least 12 characters. */
  static final int MIN_PASSWORD_LENGTH = 12;

  private static final Logger log = LoggerFactory.getLogger(InitialAdminCreator.class);

  private final AppUserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final InitialAdminProperties properties;

  InitialAdminCreator(
      AppUserRepository users, PasswordEncoder passwordEncoder, InitialAdminProperties properties) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.properties = properties;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (users.existsByRole(Role.ADMIN)) {
      return;
    }
    String login = properties.login();
    String password = properties.password();
    if (login == null || login.isBlank() || password == null || password.isBlank()) {
      log.warn(
          "No administrator exists. Set IMMOMASTER_ADMIN_INITIAL_USER_LOGIN and"
              + " IMMOMASTER_ADMIN_INITIAL_USER_PASSWORD to create one on startup.");
      return;
    }
    if (password.length() < MIN_PASSWORD_LENGTH) {
      throw new IllegalStateException(
          "Initial admin password must have at least "
              + MIN_PASSWORD_LENGTH
              + " characters (F-80)");
    }
    users.save(
        new AppUser(
            login, passwordEncoder.encode(password), "Administrator", Role.ADMIN, "system"));
    log.info("Initial administrator '{}' created.", login);
  }
}
