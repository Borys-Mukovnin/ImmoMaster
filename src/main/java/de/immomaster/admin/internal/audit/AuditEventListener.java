package de.immomaster.admin.internal.audit;

import de.immomaster.common.audit.AuditEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Persists {@link AuditEvent}s published by any module (F-81). As an application module listener it
 * runs asynchronously in its own transaction after the publishing transaction commits: rolled-back
 * actions are not logged, and a failure here never affects the business action. Events published
 * outside a transaction are not delivered, so publishers publish from transactional service
 * methods. A failed write stays as an incomplete publication in the event publication registry.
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
