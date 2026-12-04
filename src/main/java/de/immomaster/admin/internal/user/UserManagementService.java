package de.immomaster.admin.internal.user;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.admin.internal.security.UserSessions;
import de.immomaster.admin.internal.user.UserAccount.UserStatus;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.security.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * User management (F-80, E-13, UC-14): administrators create accounts, change name and role, set
 * passwords, unlock, deactivate and reactivate; every user changes their own password. Accounts are
 * never deleted by hand: the retention purge deletes deactivated accounts after 12 months (3.7).
 * Every change except a name change is written to the audit log (F-81), never with a password; a
 * name change is only recorded in {@code modified_by}/{@code modified_at}. The last-administrator
 * check cannot prevent a failed-login lock at the same moment; {@code InitialAdminCreator} is the
 * recovery path for that.
 */
@Service
@Transactional(readOnly = true)
public class UserManagementService {

  /** Object type of the audit entries. */
  public static final String AUDIT_OBJECT = "User";

  static final int MAX_LOGIN_LENGTH = 100;
  static final int MAX_NAME_LENGTH = 200;

  private final AppUserRepository users;
  private final PasswordEncoder passwordEncoder;
  private final ApplicationEventPublisher events;
  private final UserSessions sessions;
  private final Clock clock;

  @Autowired
  UserManagementService(
      AppUserRepository users,
      PasswordEncoder passwordEncoder,
      ApplicationEventPublisher events,
      UserSessions sessions,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this(users, passwordEncoder, events, sessions, Clock.system(ZoneId.of(zone)));
  }

  UserManagementService(
      AppUserRepository users,
      PasswordEncoder passwordEncoder,
      ApplicationEventPublisher events,
      UserSessions sessions,
      Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.events = events;
    this.sessions = sessions;
    this.clock = clock;
  }

  /**
   * Returns all accounts ordered by login.
   *
   * @return the accounts
   */
  @PreAuthorize("hasRole('ADMIN')")
  public List<UserAccount> findAll() {
    return users.findAllByOrderByLoginAsc().stream().map(UserManagementService::toAccount).toList();
  }

  /**
   * Returns one account.
   *
   * @param id the account
   * @return the account, or empty if it does not exist
   */
  @PreAuthorize("hasRole('ADMIN')")
  public Optional<UserAccount> findById(long id) {
    return users.findById(id).map(UserManagementService::toAccount);
  }

  /**
   * Returns whether the account is the only administrator that can still log in, so it can neither
   * be deactivated nor lose the ADMIN role. Used to hide these actions (spec 3.3.1).
   *
   * @param id the account
   * @return true for the last usable administrator
   */
  @PreAuthorize("hasRole('ADMIN')")
  public boolean isLastUsableAdmin(long id) {
    return users.findById(id).filter(AppUser::isUsableAdmin).isPresent()
        && users.countByRoleAndActiveTrueAndLockedAtIsNull(Role.ADMIN) <= 1;
  }

  /**
   * Creates an active account.
   *
   * @param login the login, required, unique regardless of case, no spaces
   * @param displayName the display name, required
   * @param role the role, required
   * @param password the initial password, checked by {@link PasswordPolicy}
   * @return the ID of the new account
   * @throws BusinessException with a German message if an input is invalid or the login exists
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public long create(String login, String displayName, Role role, String password) {
    String cleanLogin = validLogin(login);
    String cleanName = validName(displayName);
    requireRole(role);
    PasswordPolicy.check(password);
    if (users.existsByLoginIgnoreCase(cleanLogin)) {
      throw duplicateLogin(cleanLogin);
    }
    AppUser user;
    try {
      user =
          users.saveAndFlush(
              new AppUser(cleanLogin, passwordEncoder.encode(password), cleanName, role, actor()));
    } catch (DataIntegrityViolationException e) {
      // created concurrently with the same login
      throw duplicateLogin(cleanLogin);
    }
    audit("USER_CREATED", user, Map.of("role", role.name()));
    return user.getId();
  }

  /**
   * Changes display name and role. An administrator who is the last usable one (active, not locked)
   * cannot lose the ADMIN role.
   *
   * @param id the account
   * @param displayName the display name, required
   * @param role the role, required
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if an input is invalid, the account does not
   *     exist or it is the last usable administrator
   * @throws OptimisticLockingFailureException if the account was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void update(long id, String displayName, Role role, long expectedVersion) {
    String cleanName = validName(displayName);
    requireRole(role);
    AppUser user = load(id, expectedVersion);
    Role oldRole = user.getRole();
    if (oldRole == Role.ADMIN && role != Role.ADMIN) {
      requireOtherUsableAdmin(user, "Der letzte aktive Administrator muss Administrator bleiben.");
    }
    user.update(cleanName, role, actor(), clock.instant());
    users.flush();
    if (oldRole != role) {
      audit("USER_ROLE_CHANGED", user, Map.of("from", oldRole.name(), "to", role.name()));
      endSessionsAfterCommit(user);
    }
  }

  /**
   * Sets a new password for an account, e.g. when a user forgot theirs.
   *
   * @param id the account
   * @param password the new password, checked by {@link PasswordPolicy}
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the password violates the policy or the
   *     account does not exist
   * @throws OptimisticLockingFailureException if the account was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void setPassword(long id, String password, long expectedVersion) {
    PasswordPolicy.check(password);
    AppUser user = load(id, expectedVersion);
    user.changePassword(passwordEncoder.encode(password), actor(), clock.instant());
    users.flush();
    audit("USER_PASSWORD_SET", user, Map.of());
    endSessionsAfterCommit(user);
  }

  /**
   * Unlocks an account locked after failed logins and resets its failure counter.
   *
   * @param id the account
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the account does not exist or is not locked
   * @throws OptimisticLockingFailureException if the account was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void unlock(long id, long expectedVersion) {
    AppUser user = load(id, expectedVersion);
    if (!user.isLocked()) {
      throw new BusinessException("Das Konto ist nicht gesperrt.");
    }
    user.unlock(actor(), clock.instant());
    users.flush();
    audit("USER_UNLOCKED", user, Map.of());
  }

  /**
   * Deactivates an account: it can no longer log in and is deleted 12 months after today by the
   * retention purge (3.7). The last usable administrator cannot be deactivated.
   *
   * @param id the account
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the account does not exist, is already
   *     deactivated or is the last usable administrator
   * @throws OptimisticLockingFailureException if the account was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void deactivate(long id, long expectedVersion) {
    AppUser user = load(id, expectedVersion);
    if (!user.isActive()) {
      throw new BusinessException("Das Konto ist bereits deaktiviert.");
    }
    if (user.getRole() == Role.ADMIN) {
      requireOtherUsableAdmin(
          user, "Der letzte aktive Administrator kann nicht deaktiviert werden.");
    }
    user.deactivate(LocalDate.now(clock), actor(), clock.instant());
    users.flush();
    audit("USER_DEACTIVATED", user, Map.of());
    endSessionsAfterCommit(user);
  }

  /**
   * Reactivates a deactivated account and clears its deactivation date, so it is not purged.
   *
   * @param id the account
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the account does not exist or is active
   * @throws OptimisticLockingFailureException if the account was changed in the meantime
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public void reactivate(long id, long expectedVersion) {
    AppUser user = load(id, expectedVersion);
    if (user.isActive()) {
      throw new BusinessException("Das Konto ist bereits aktiv.");
    }
    user.reactivate(actor(), clock.instant());
    users.flush();
    audit("USER_REACTIVATED", user, Map.of());
  }

  /**
   * Changes the password of the logged-in user after checking the current one.
   *
   * @param currentPassword the current password
   * @param newPassword the new password, checked by {@link PasswordPolicy}
   * @throws BusinessException with a German message if the current password is wrong or the new one
   *     violates the policy or equals the current one. A wrong current password counts as a failed
   *     login (lock after 5, F-80) and is audited; that is committed despite the exception.
   */
  @Transactional(noRollbackFor = BusinessException.class)
  @PreAuthorize("isAuthenticated()")
  public void changeOwnPassword(String currentPassword, String newPassword) {
    String login = actor();
    AppUser user =
        users
            .findByLogin(login)
            .orElseThrow(() -> new BusinessException("Ihr Benutzerkonto wurde nicht gefunden."));
    if (currentPassword == null
        || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
      // otherwise a taken-over session could guess the password without limit
      audit("PASSWORD_CHANGE_FAILED", user, Map.of());
      users.registerFailedLogin(login);
      if (users.lockIfLimitReached(login, AppUser.MAX_FAILED_LOGIN_ATTEMPTS, clock.instant())
          == 1) {
        events.publishEvent(
            new AuditEvent("ACCOUNT_LOCKED", null, null, login, clock.instant(), Map.of()));
        endSessionsAfterCommit(login, null); // a locked account must not stay usable
      }
      throw new BusinessException("Das aktuelle Passwort ist nicht korrekt.");
    }
    PasswordPolicy.check(newPassword);
    if (newPassword.equals(currentPassword)) {
      throw new BusinessException("Das neue Passwort muss sich vom aktuellen unterscheiden.");
    }
    user.changePassword(passwordEncoder.encode(newPassword), login, clock.instant());
    users.flush();
    audit("PASSWORD_CHANGED", user, Map.of());
    // a session taken over elsewhere must not survive the change; the current one stays open
    endSessionsAfterCommit(login, currentSessionId());
  }

  private AppUser load(long id, long expectedVersion) {
    AppUser user =
        users
            .findById(id)
            .orElseThrow(() -> new BusinessException("Das Benutzerkonto wurde nicht gefunden."));
    if (user.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("user " + id + " was changed meanwhile");
    }
    return user;
  }

  /**
   * Fails unless another usable administrator remains. Locks all administrator rows, so two
   * administrators cannot remove each other's rights at the same time.
   */
  private void requireOtherUsableAdmin(AppUser user, String message) {
    if (!user.isUsableAdmin()) {
      return; // a locked or inactive admin does not count as usable anyway
    }
    boolean otherExists =
        users.findAllByRole(Role.ADMIN).stream()
            .anyMatch(other -> !other.getId().equals(user.getId()) && other.isUsableAdmin());
    if (!otherExists) {
      throw new BusinessException(message);
    }
  }

  /**
   * Ends the user's open sessions once the change is committed, so the new role, status or password
   * applies at once and not only at the next login (spec 3.3.1).
   */
  private void endSessionsAfterCommit(AppUser user) {
    endSessionsAfterCommit(user.getLogin(), null);
  }

  private void endSessionsAfterCommit(String login, String keepSessionId) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              sessions.expireAllExcept(login, keepSessionId);
            }
          });
    } else {
      sessions.expireAllExcept(login, keepSessionId);
    }
  }

  private static String currentSessionId() {
    RequestAttributes request = RequestContextHolder.getRequestAttributes();
    return request == null ? null : request.getSessionId();
  }

  private void audit(String action, AppUser user, Map<String, String> details) {
    events.publishEvent(
        new AuditEvent(
            action, AUDIT_OBJECT, String.valueOf(user.getId()), actor(), clock.instant(), details));
  }

  private static String actor() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth == null ? null : auth.getName();
  }

  private static String validLogin(String login) {
    String clean = login == null ? "" : login.strip();
    if (clean.isEmpty()) {
      throw new BusinessException("Bitte einen Benutzernamen angeben.");
    }
    if (clean.length() > MAX_LOGIN_LENGTH) {
      throw new BusinessException(
          "Der Benutzername darf höchstens " + MAX_LOGIN_LENGTH + " Zeichen lang sein.");
    }
    if (clean.codePoints().anyMatch(Character::isWhitespace)) {
      throw new BusinessException("Der Benutzername darf keine Leerzeichen enthalten.");
    }
    return clean;
  }

  private static String validName(String name) {
    String clean = name == null ? "" : name.strip();
    if (clean.isEmpty()) {
      throw new BusinessException("Bitte einen Namen angeben.");
    }
    if (clean.length() > MAX_NAME_LENGTH) {
      throw new BusinessException(
          "Der Name darf höchstens " + MAX_NAME_LENGTH + " Zeichen lang sein.");
    }
    return clean;
  }

  private static void requireRole(Role role) {
    if (role == null) {
      throw new BusinessException("Bitte eine Rolle auswählen.");
    }
  }

  private static BusinessException duplicateLogin(String login) {
    return new BusinessException("Den Benutzernamen „" + login + "“ gibt es schon.");
  }

  private static UserAccount toAccount(AppUser user) {
    UserStatus status =
        !user.isActive()
            ? UserStatus.DEACTIVATED
            : user.isLocked() ? UserStatus.LOCKED : UserStatus.ACTIVE;
    return new UserAccount(
        user.getId(),
        user.getLogin(),
        user.getDisplayName(),
        user.getRole(),
        status,
        user.getDeactivatedOn(),
        user.getVersion());
  }
}
