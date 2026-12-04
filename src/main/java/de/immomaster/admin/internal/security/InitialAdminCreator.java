package de.immomaster.admin.internal.security;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.admin.internal.user.PasswordPolicy;
import de.immomaster.common.security.Role;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first administrator from environment variables when no usable ADMIN exists (B-6).
 * Also the documented recovery path: if every admin is locked or inactive, restarting with the env
 * vars set restores the configured login as an active, unlocked admin with the new password.
 */
@Component
@EnableConfigurationProperties(InitialAdminProperties.class)
class InitialAdminCreator implements ApplicationRunner {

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
    if (users.existsByRoleAndActiveTrueAndLockedAtIsNull(Role.ADMIN)) {
      return;
    }
    String login = properties.login();
    String password = properties.password();
    if (login == null || login.isBlank() || password == null || password.isBlank()) {
      log.warn(
          "No usable administrator exists. Set IMMOMASTER_ADMIN_INITIAL_USER_LOGIN and"
              + " IMMOMASTER_ADMIN_INITIAL_USER_PASSWORD to create one on startup.");
      return;
    }
    if (PasswordPolicy.violation(password) != null) {
      throw new IllegalStateException(
          "Initial admin password violates the password policy (F-80): at least "
              + PasswordPolicy.MIN_LENGTH
              + " characters and at most "
              + PasswordPolicy.MAX_BYTES
              + " bytes");
    }
    String hash = passwordEncoder.encode(password);
    users
        .findByLogin(login)
        .ifPresentOrElse(
            existing -> {
              existing.restoreAsInitialAdmin(hash, Instant.now());
              log.warn(
                  "Administrator '{}' restored from environment (unlocked, new password).", login);
            },
            () -> {
              users.save(new AppUser(login, hash, "Administrator", Role.ADMIN, "system"));
              log.info("Initial administrator '{}' created.", login);
            });
  }
}
