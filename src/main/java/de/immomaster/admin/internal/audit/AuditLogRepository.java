package de.immomaster.admin.internal.audit;

import org.springframework.data.repository.Repository;

/** Append-only persistence for {@link AuditLogEntry}: no update or delete (F-81). */
interface AuditLogRepository extends Repository<AuditLogEntry, Long> {

  AuditLogEntry save(AuditLogEntry entry);
}
