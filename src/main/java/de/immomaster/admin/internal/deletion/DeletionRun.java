package de.immomaster.admin.internal.deletion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Deletion run (Löschlauf, F-82): the former tenants due for anonymization, waiting for the
 * administrator's decision. Contains no personal data (spec 3.7).
 */
@Entity
@Table(name = "deletion_run")
public class DeletionRun {

  /** Content of the JSON column. */
  record Details(List<StoredProposal> proposals) {

    static Details of(List<DeletionProposal> proposals) {
      return new Details(
          proposals.stream()
              .map(p -> new StoredProposal(p.personId(), p.leaseIds(), p.dueSince().toString()))
              .toList());
    }
  }

  /** {@link DeletionProposal} with an ISO date as text: Hibernate's JSON mapper has no dates. */
  record StoredProposal(long personId, List<Long> leaseIds, String dueSince) {}

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "detected_at", nullable = false)
  private Instant detectedAt;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private DeletionRunStatus status = DeletionRunStatus.PROPOSED;

  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  @Column(name = "confirmed_by", length = 100)
  private String confirmedBy;

  /**
   * Number of persons: proposed while the run waits (the dashboard alert of reporting shows it and
   * skips runs with 0), anonymized once it is decided.
   */
  @Column(name = "affected_count", nullable = false)
  private int affectedCount;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "details")
  private Details details;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 100, updatable = false)
  private String createdBy;

  @Column(name = "modified_at")
  private Instant modifiedAt;

  @Column(name = "modified_by", length = 100)
  private String modifiedBy;

  /** Optimistic locking (F-85). */
  @Version private long version;

  protected DeletionRun() {}

  /**
   * Creates a proposed run.
   *
   * @param proposals who is due, not empty
   * @param detectedAt when they were detected
   * @param user the login of the administrator, or "system" for the monthly job
   */
  DeletionRun(List<DeletionProposal> proposals, Instant detectedAt, String user) {
    this.details = Details.of(proposals);
    this.affectedCount = proposals.size();
    this.detectedAt = detectedAt;
    this.createdAt = detectedAt;
    this.createdBy = user;
  }

  /** Replaces the proposals of an undecided run with those of a new detection. */
  void replaceProposals(List<DeletionProposal> proposals, Instant now, String user) {
    requireProposed();
    this.details = Details.of(proposals);
    this.affectedCount = proposals.size();
    this.detectedAt = now;
    modified(now, user);
  }

  /** Closes an undecided run because nobody is due any more; {@code confirmedBy} stays empty. */
  void cancelAsObsolete(Instant now, String user) {
    requireProposed();
    this.status = DeletionRunStatus.CANCELLED;
    this.affectedCount = 0;
    modified(now, user);
  }

  private void requireProposed() {
    if (status != DeletionRunStatus.PROPOSED) {
      throw new IllegalStateException("Deletion run " + id + " is already " + status);
    }
  }

  private void modified(Instant now, String user) {
    this.modifiedAt = now;
    this.modifiedBy = user;
  }

  public Long getId() {
    return id;
  }

  public Instant getDetectedAt() {
    return detectedAt;
  }

  public DeletionRunStatus getStatus() {
    return status;
  }

  public Instant getConfirmedAt() {
    return confirmedAt;
  }

  public String getConfirmedBy() {
    return confirmedBy;
  }

  public int getAffectedCount() {
    return affectedCount;
  }

  public List<DeletionProposal> getProposals() {
    if (details == null || details.proposals() == null) {
      return List.of();
    }
    return details.proposals().stream()
        .map(p -> new DeletionProposal(p.personId(), p.leaseIds(), LocalDate.parse(p.dueSince())))
        .toList();
  }

  public long getVersion() {
    return version;
  }
}
