package de.immomaster.masterdata.internal;

import de.immomaster.common.DateRange;
import de.immomaster.masterdata.UnitBlockData;
import de.immomaster.masterdata.UnitBlockDetails;
import de.immomaster.masterdata.UnitBlockSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.envers.Audited;

/** Block of a rental unit for a period (Sperrvermerk, F-02) on table {@code unit_block}. */
@Entity
@Table(name = "unit_block")
@Audited
public class UnitBlock extends MasterdataEntity {

  @Column(name = "rental_unit_id", nullable = false, updatable = false)
  private Long rentalUnitId;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to")
  private LocalDate validTo;

  @Column(nullable = false, length = 500)
  private String reason;

  protected UnitBlock() {}

  UnitBlock(Long rentalUnitId, UnitBlockData data) {
    this.rentalUnitId = rentalUnitId;
    apply(data);
  }

  /** Takes over all editable fields; the caller has validated them. */
  final void apply(UnitBlockData data) {
    validFrom = data.validFrom();
    validTo = data.validTo();
    reason = data.reason();
  }

  Long getRentalUnitId() {
    return rentalUnitId;
  }

  UnitBlockSummary toSummary() {
    return new UnitBlockSummary(new DateRange(validFrom, validTo), reason);
  }

  UnitBlockDetails toDetails() {
    return new UnitBlockDetails(
        getId(), new UnitBlockData(validFrom, validTo, reason), getVersion());
  }
}
