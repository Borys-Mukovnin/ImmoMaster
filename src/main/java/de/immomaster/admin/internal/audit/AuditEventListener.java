package de.immomaster.admin.internal.audit;

import de.immomaster.common.audit.AuditEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Persists {@link AuditEvent}s published by any module (F-81). As an application module listener it
 * runs asynchronously after the publishing transaction commits: rolled-back actions are not logged,
 * and a failure here never affects the business action. Failed publications stay incomplete in the
 * event publication registry and can be resubmitted.
 */
@Component
class AuditEventListener {

  private final AuditLogWriter writer;

  AuditEventListener(AuditLogWriter writer) {
    this.writer = writer;
  }

  @ApplicationModuleListener
  void on(AuditEvent event) {
    writer.record(event);
  }
}
