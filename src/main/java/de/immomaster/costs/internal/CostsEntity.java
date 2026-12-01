package de.immomaster.costs.internal;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Common columns of all costs tables: identity ID, optimistic-lock version (F-85) and change
 * timestamps. Who changed a record is recorded by the Envers revision (F-81), so {@code
 * created_by}/{@code modified_by} are not mapped yet.
 */
@MappedSuperclass
public abstract class CostsEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Version private long version;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "modified_at")
  private Instant modifiedAt;

  /**
   * Returns the database ID.
   *
   * @return the ID, null before the first save
   */
  public Long getId() {
    return id;
  }

  /**
   * Returns the optimistic-lock version.
   *
   * @return the version
   */
  public long getVersion() {
    return version;
  }
}
