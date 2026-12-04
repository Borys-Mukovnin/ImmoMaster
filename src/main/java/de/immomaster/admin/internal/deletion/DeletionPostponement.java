package de.immomaster.admin.internal.deletion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A due former tenant kept off the deletion run until a follow-up date (F-82, UC-15 alternative
 * 3a). The reason may contain personal data: it is deleted with the row when the person is
 * anonymized and never written to the audit log or a deletion run.
 */
@Entity
@Table(name = "deletion_postponement")
public class DeletionPostponement {

  /** Longest reason, as in the table. */
  public static final int MAX_REASON_LENGTH = 500;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "person_id", nullable = false, updatable = false)
  private long personId;

  @Column(nullable = false, length = MAX_REASON_LENGTH)
  private String reason;

  @Column(name = "follow_up_date", nullable = false)
  private LocalDate followUpDate;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 100)
  private String createdBy;

  /** Optimistic locking (F-85). */
  @Version private long version;

  protected DeletionPostponement() {}

  DeletionPostponement(
      long personId, String reason, LocalDate followUpDate, Instant now, String user) {
    this.personId = personId;
    change(reason, followUpDate, now, user);
  }

  /** Postpones again, e.g. after the follow-up date has passed. */
  void change(String reason, LocalDate followUpDate, Instant now, String user) {
    this.reason = reason;
    this.followUpDate = followUpDate;
    this.createdAt = now;
    this.createdBy = user;
  }

  /** Whether the person is still kept off the deletion run on a day. */
  boolean isActiveOn(LocalDate day) {
    return followUpDate.isAfter(day);
  }

  public Long getId() {
    return id;
  }

  public long getPersonId() {
    return personId;
  }

  public String getReason() {
    return reason;
  }

  public LocalDate getFollowUpDate() {
    return followUpDate;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public long getVersion() {
    return version;
  }
}
