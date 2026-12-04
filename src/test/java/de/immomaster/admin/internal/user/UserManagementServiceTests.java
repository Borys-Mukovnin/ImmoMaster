package de.immomaster.admin.internal.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.admin.internal.user.UserAccount.UserStatus;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.security.Role;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** User management against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(username = "boss", roles = "ADMIN")
class UserManagementServiceTests {

  private static final String PASSWORD = "sehr-geheimes-pw-1";

  @Autowired UserManagementService service;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  private long bossId;

  @BeforeEach
  void setUp() {
    // only the accounts of this test count, so "the last administrator" is well defined
    jdbc.update("UPDATE app_user SET active = FALSE WHERE role = 'ADMIN'");
    // via the repository: setUp runs with the role of the test method, e.g. CLERK
    bossId =
        users
            .saveAndFlush(
                new AppUser("boss", passwordEncoder.encode(PASSWORD), "Chefin", Role.ADMIN, "t"))
            .getId();
  }

  private UserAccount account(long id) {
    em.flush();
    em.clear();
    return service.findById(id).orElseThrow();
  }

  private List<AuditEvent> audit(String action) {
    return events.stream(AuditEvent.class).filter(e -> e.action().equals(action)).toList();
  }

  @Test
  @DisplayName("F-80: admin creates an account with a BCrypt hash; the audit entry has no password")
  void creates() {
    long id = service.create(" smuster ", " Sabine Muster ", Role.CLERK, PASSWORD);
    UserAccount account = account(id);
    assertThat(account.login()).isEqualTo("smuster");
    assertThat(account.displayName()).isEqualTo("Sabine Muster");
    assertThat(account.role()).isEqualTo(Role.CLERK);
    assertThat(account.status()).isEqualTo(UserStatus.ACTIVE);
    AppUser stored = users.findById(id).orElseThrow();
    assertThat(stored.getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
    assertThat(passwordEncoder.matches(PASSWORD, stored.getPasswordHash())).isTrue();

    AuditEvent created = audit("USER_CREATED").getLast();
    assertThat(created.objectId()).isEqualTo(String.valueOf(id));
    assertThat(created.actor()).isEqualTo("boss");
    assertThat(created.details()).containsEntry("role", "CLERK");
    assertThat(created.details().values()).noneMatch(v -> v.contains(PASSWORD));
  }

  @Test
  @DisplayName("F-80: the login is unique regardless of case and has no spaces")
  void loginRules() {
    service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    assertThatThrownBy(() -> service.create("SMuster", "Andere", Role.CLERK, PASSWORD))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("gibt es schon");
    assertThatThrownBy(() -> service.create("s muster", "Andere", Role.CLERK, PASSWORD))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Leerzeichen");
    assertThatThrownBy(() -> service.create(" ", "Andere", Role.CLERK, PASSWORD))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> service.create("neu", " ", Role.CLERK, PASSWORD))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Namen");
    assertThatThrownBy(() -> service.create("neu", "Neu", null, PASSWORD))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Rolle");
  }

  @Test
  @DisplayName("F-80: the password policy is checked for every password that is set")
  void passwordPolicyEverywhere() {
    assertThatThrownBy(() -> service.create("kurz", "Kurz", Role.CLERK, "elf-zeichen"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("mindestens 12 Zeichen");
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    long version = account(id).version();
    assertThatThrownBy(() -> service.setPassword(id, "x".repeat(73), version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zu lang");
  }

  @Test
  @DisplayName("F-80: admin changes name and role; a role change is audited")
  void updatesNameAndRole() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    service.update(id, "Sabine Müller", Role.MANAGEMENT, account(id).version());
    UserAccount account = account(id);
    assertThat(account.displayName()).isEqualTo("Sabine Müller");
    assertThat(account.role()).isEqualTo(Role.MANAGEMENT);
    assertThat(audit("USER_ROLE_CHANGED"))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.details()).containsEntry("from", "CLERK").containsEntry("to", "MANAGEMENT");
        });

    service.update(id, "Sabine M.", Role.MANAGEMENT, account.version());
    assertThat(audit("USER_ROLE_CHANGED")).hasSize(1); // name only: no role change entry
  }

  @Test
  @DisplayName("F-80: admin sets a new password; the old one stops working")
  void setsPassword() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    service.setPassword(id, "ganz-neues-passwort", account(id).version());
    String hash = users.findById(id).orElseThrow().getPasswordHash();
    assertThat(passwordEncoder.matches("ganz-neues-passwort", hash)).isTrue();
    assertThat(passwordEncoder.matches(PASSWORD, hash)).isFalse();
    assertThat(audit("USER_PASSWORD_SET"))
        .singleElement()
        .satisfies(e -> assertThat(e.details()).isEmpty());
  }

  @Test
  @DisplayName("F-80: unlocking a locked account also resets the failure counter")
  void unlocks() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    jdbc.update(
        "UPDATE app_user SET failed_login_attempts = 5, locked_at = now() WHERE id = ?", id);
    UserAccount locked = account(id);
    assertThat(locked.status()).isEqualTo(UserStatus.LOCKED);

    service.unlock(id, locked.version());

    AppUser stored = users.findById(account(id).id()).orElseThrow();
    assertThat(stored.isLocked()).isFalse();
    assertThat(stored.getFailedLoginAttempts()).isZero();
    assertThat(audit("USER_UNLOCKED")).hasSize(1);
    assertThatThrownBy(() -> service.unlock(id, account(id).version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gesperrt");
  }

  @Test
  @DisplayName("F-80: deactivating sets deactivated_on, reactivating clears it (3.7 purge)")
  void deactivatesAndReactivates() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    service.deactivate(id, account(id).version());
    UserAccount deactivated = account(id);
    assertThat(deactivated.status()).isEqualTo(UserStatus.DEACTIVATED);
    assertThat(deactivated.deactivatedOn())
        .isNotNull()
        .isBeforeOrEqualTo(LocalDate.now().plusDays(1));
    assertThat(users.findById(id).orElseThrow().isActive()).isFalse();
    assertThatThrownBy(() -> service.deactivate(id, deactivated.version()))
        .isInstanceOf(BusinessException.class);

    service.reactivate(id, deactivated.version());
    UserAccount active = account(id);
    assertThat(active.status()).isEqualTo(UserStatus.ACTIVE);
    assertThat(active.deactivatedOn()).isNull();
    assertThat(audit("USER_DEACTIVATED")).hasSize(1);
    assertThat(audit("USER_REACTIVATED")).hasSize(1);
  }

  @Test
  @DisplayName("F-80: the last usable administrator cannot be deactivated or lose the ADMIN role")
  void lastAdministrator() {
    long version = account(bossId).version();
    assertThatThrownBy(() -> service.deactivate(bossId, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("letzte aktive Administrator");
    assertThatThrownBy(() -> service.update(bossId, "Chefin", Role.CLERK, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("letzte aktive Administrator");

    // a locked administrator does not count as usable
    long lockedAdmin = service.create("admin2", "Vertretung", Role.ADMIN, PASSWORD);
    jdbc.update("UPDATE app_user SET locked_at = now() WHERE id = ?", lockedAdmin);
    assertThatThrownBy(() -> service.deactivate(bossId, account(bossId).version()))
        .isInstanceOf(BusinessException.class);
    // but it can itself be deactivated, the usable one remains
    service.deactivate(lockedAdmin, account(lockedAdmin).version());

    // with a second usable administrator, both actions work
    long second = service.create("admin3", "Zweite", Role.ADMIN, PASSWORD);
    service.update(bossId, "Chefin", Role.CLERK, account(bossId).version());
    assertThat(account(bossId).role()).isEqualTo(Role.CLERK);
    assertThatThrownBy(() -> service.deactivate(second, account(second).version()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("F-85: a stale version is rejected")
  void staleVersion() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    long version = account(id).version();
    service.update(id, "Neu", Role.CLERK, version);
    em.flush();
    assertThatThrownBy(() -> service.update(id, "Anders", Role.CLERK, version))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> service.deactivate(id, version))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @WithMockUser(username = "smuster", roles = "CLERK")
  @DisplayName("F-80: every user changes their own password after entering the current one")
  void changesOwnPassword() {
    users.save(
        new AppUser("smuster", passwordEncoder.encode(PASSWORD), "Sabine", Role.CLERK, "test"));

    assertThatThrownBy(() -> service.changeOwnPassword("falsch-falsch-1", "neues-passwort-1"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("aktuelle Passwort");
    assertThatThrownBy(() -> service.changeOwnPassword(PASSWORD, "kurz"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("mindestens 12");
    assertThatThrownBy(() -> service.changeOwnPassword(PASSWORD, PASSWORD))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("unterscheiden");

    service.changeOwnPassword(PASSWORD, "neues-passwort-1");
    String hash = users.findByLogin("smuster").orElseThrow().getPasswordHash();
    assertThat(passwordEncoder.matches("neues-passwort-1", hash)).isTrue();
    assertThat(audit("PASSWORD_CHANGED"))
        .singleElement()
        .satisfies(e -> assertThat(e.actor()).isEqualTo("smuster"));
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-80: a clerk cannot manage users")
  void clerkDenied() {
    assertThatThrownBy(service::findAll).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.create("x", "x", Role.ADMIN, PASSWORD))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-80: management cannot manage users")
  void managementDenied() {
    assertThatThrownBy(() -> service.deactivate(bossId, 0))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(username = "smuster", roles = "CLERK")
  @DisplayName("F-80: wrong current passwords count as failed logins and lock after 5; audited")
  void wrongCurrentPasswordCounts() {
    users.saveAndFlush(
        new AppUser("smuster", passwordEncoder.encode(PASSWORD), "Sabine", Role.CLERK, "test"));
    for (int i = 0; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS; i++) {
      assertThatThrownBy(() -> service.changeOwnPassword("falsch-falsch-1", "neues-passwort-1"))
          .isInstanceOf(BusinessException.class);
    }
    em.clear();
    AppUser stored = users.findByLogin("smuster").orElseThrow();
    assertThat(stored.getFailedLoginAttempts()).isEqualTo(AppUser.MAX_FAILED_LOGIN_ATTEMPTS);
    assertThat(stored.isLocked()).isTrue();
    assertThat(audit("PASSWORD_CHANGE_FAILED"))
        .hasSize(AppUser.MAX_FAILED_LOGIN_ATTEMPTS)
        .allSatisfy(e -> assertThat(e.details()).isEmpty());
    assertThat(audit("ACCOUNT_LOCKED"))
        .singleElement()
        .satisfies(e -> assertThat(e.actor()).isEqualTo("smuster"));
  }

  @Test
  @DisplayName("F-80: password events carry no password or hash in the audit details")
  void passwordEventsWithoutDetails() {
    long id = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    service.setPassword(id, "ganz-neues-passwort", account(id).version());
    assertThat(audit("USER_PASSWORD_SET")).allSatisfy(e -> assertThat(e.details()).isEmpty());
    assertThat(events.stream(AuditEvent.class))
        .allSatisfy(e ->
            assertThat(e.details().values())
                .noneMatch(
                    v -> v.contains(PASSWORD) || v.contains("ganz-neues") || v.startsWith("$2")));
  }

  @Test
  @DisplayName("F-80: only the last usable administrator is reported as such")
  void lastUsableAdmin() {
    assertThat(service.isLastUsableAdmin(bossId)).isTrue();
    long clerk = service.create("smuster", "Sabine Muster", Role.CLERK, PASSWORD);
    assertThat(service.isLastUsableAdmin(clerk)).isFalse();
    service.create("admin2", "Zweite", Role.ADMIN, PASSWORD);
    assertThat(service.isLastUsableAdmin(bossId)).isFalse();
  }
}
