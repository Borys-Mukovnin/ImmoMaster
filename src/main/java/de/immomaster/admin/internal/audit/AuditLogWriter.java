package de.immomaster.admin.internal.audit;

import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.audit.AuditEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes audit log entries (F-81). The actor's login is only used to resolve the account; the log
 * itself stores the account ID, so an unknown login (e.g. a mistyped password entered as user name)
 * is never written to the database.
 */
@Service
public class AuditLogWriter {

  private static final Logger log = LoggerFactory.getLogger(AuditLogWriter.class);

  private final AuditLogRepository entries;
  private final AppUserRepository users;

  AuditLogWriter(AuditLogRepository entries, AppUserRepository users) {
    this.entries = entries;
    this.users = users;
  }

  /**
   * Stores the event in its own transaction, so it is kept even if the caller's transaction rolls
   * back and cannot break it.
   *
   * @param event the event; its actor may be null or unknown, then no account is linked
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void record(AuditEvent event) {
    Long appUserId =
        event.actor() == null
            ? null
            : users.findByLogin(event.actor()).map(AppUser::getId).orElse(null);
    entries.save(
        new AuditLogEntry(
            appUserId,
            event.occurredAt(),
            event.action(),
            event.objectType(),
            event.objectId(),
            event.details()));
  }

  /**
   * Like {@link #record(AuditEvent)}, but never throws: for audit entries written while handling a
   * login, where a broken audit log must not turn the login into an error.
   *
   * @param event the event
   */
  public void recordQuietly(AuditEvent event) {
    try {
      record(event);
    } catch (RuntimeException e) {
      log.error("Could not write audit log entry {}", event.action(), e);
    }
  }
}
