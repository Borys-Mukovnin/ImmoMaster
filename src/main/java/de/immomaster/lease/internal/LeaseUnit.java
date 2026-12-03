package de.immomaster.lease.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.hibernate.envers.Audited;

/**
 * Lease unit (Vertragsposition, F-10): links the lease to a rental unit with a share 0 &lt; a ≤ 1
 * and a validity period. The rental unit belongs to masterdata and is referenced by ID only.
 */
@Entity
@Table(name = "lease_unit")
@Audited
public class LeaseUnit extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "lease_id", nullable = false, updatable = false)
  private Lease lease;

  @Column(name = "rental_unit_id", nullable = false)
  private Long rentalUnitId;

  @Column(nullable = false, precision = 5, scale = 4)
  private BigDecimal share;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to")
  private LocalDate validTo;

  protected LeaseUnit() {}

  public LeaseUnit(Long rentalUnitId, BigDecimal share, LocalDate validFrom, LocalDate validTo) {
    this.rentalUnitId = rentalUnitId;
    this.share = share;
    this.validFrom = validFrom;
    this.validTo = validTo;
  }

  void assignTo(Lease lease) {
    this.lease = lease;
  }

  public Lease getLease() {
    return lease;
  }

  public Long getRentalUnitId() {
    return rentalUnitId;
  }

  public BigDecimal getShare() {
    return share;
  }

  public LocalDate getValidFrom() {
    return validFrom;
  }

  public LocalDate getValidTo() {
    return validTo;
  }

  /** Sets the last day the lease holds the unit, e.g. when the lease ends (F-13). */
  void endOn(LocalDate validTo) {
    this.validTo = validTo;
  }
}
