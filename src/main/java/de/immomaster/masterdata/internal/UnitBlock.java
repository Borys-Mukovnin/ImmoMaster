package de.immomaster.masterdata.internal;

import de.immomaster.common.DateRange;
import de.immomaster.masterdata.UnitBlockSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import org.hibernate.envers.Audited;

/** Block of a rental unit for a period (Sperrvermerk, F-02) on table {@code unit_block}. */
@Entity
@Table(name = "unit_block")
@Audited
public class UnitBlock {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "rental_unit_id", nullable = false)
  private Long rentalUnitId;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to")
  private LocalDate validTo;

  @Column(nullable = false, length = 500)
  private String reason;

  @Version private long version;

  protected UnitBlock() {}

  Long getRentalUnitId() {
    return rentalUnitId;
  }

  UnitBlockSummary toSummary() {
    return new UnitBlockSummary(new DateRange(validFrom, validTo), reason);
  }
}
