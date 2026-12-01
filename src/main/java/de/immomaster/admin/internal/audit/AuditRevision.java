package de.immomaster.admin.internal.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.envers.RevisionEntity;
import org.hibernate.envers.RevisionNumber;
import org.hibernate.envers.RevisionTimestamp;

/**
 * Envers revision (F-81): replaces the default revision entity so that every revision of person,
 * lease and financial data also records the acting user. Mapped to {@code revinfo}, which every
 * module's {@code *_aud} table references; id generation keeps the sequence and allocation size of
 * the baseline migration.
 */
@Entity
@Table(name = "revinfo")
@RevisionEntity(AuditRevisionListener.class)
public class AuditRevision {

  /** Stored when no user is authenticated (scheduler, startup, migrations run by the app). */
  public static final String SYSTEM_USER = "system";

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "revinfo_seq")
  @SequenceGenerator(name = "revinfo_seq", sequenceName = "revinfo_seq", allocationSize = 50)
  @RevisionNumber
  @Column(name = "rev")
  private int id;

  @RevisionTimestamp
  @Column(name = "revtstmp")
  private long timestamp;

  @Column(name = "username", length = 100)
  private String username;

  /** Revision number, referenced as {@code rev} by every {@code *_aud} table. */
  public int getId() {
    return id;
  }

  /** Point in time the revision was written. */
  public Instant getTimestamp() {
    return Instant.ofEpochMilli(timestamp);
  }

  /** Login of the user who made the change, or {@link #SYSTEM_USER}. */
  public String getUsername() {
    return username;
  }

  void setUsername(String username) {
    this.username = username;
  }
}
