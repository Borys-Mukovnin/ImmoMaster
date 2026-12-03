package de.immomaster.reporting.web;

import de.immomaster.common.audit.AuditEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logs the CSV exports of the reports in the audit log (F-81). The audit log only receives events
 * published inside a transaction (it writes them after the commit), but the export controllers run
 * without one. So they publish through this component.
 */
@Component
class ExportAudit {

  private final ApplicationEventPublisher events;

  ExportAudit(ApplicationEventPublisher events) {
    this.events = events;
  }

  /**
   * Publishes the event in its own transaction, so the audit log stores it after the commit.
   *
   * @param event the export event
   */
  @Transactional
  public void record(AuditEvent event) {
    events.publishEvent(event);
  }
}
