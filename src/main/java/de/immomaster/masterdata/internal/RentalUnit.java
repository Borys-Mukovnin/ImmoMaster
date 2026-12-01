package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockSummary;
import de.immomaster.masterdata.UnitType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.envers.Audited;

/**
 * Rental unit (Mieteinheit, F-02) on table {@code rental_unit}. The property is referenced by ID
 * only; blocks live in {@link UnitBlock} and are loaded per batch, which keeps the entity free of
 * collection mappings.
 */
@Entity
@Table(name = "rental_unit")
@Audited
public class RentalUnit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @Column(nullable = false, length = 30)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(name = "unit_type", nullable = false, length = 20)
  private UnitType unitType;

  @Column(length = 200)
  private String location;

  @Column(name = "living_area", precision = 10, scale = 2)
  private BigDecimal livingArea;

  @Column(name = "rentable_from")
  private LocalDate rentableFrom;

  @Column(name = "rentable_until")
  private LocalDate rentableUntil;

  @Version private long version;

  protected RentalUnit() {}

  Long getId() {
    return id;
  }

  RentalUnitSummary toSummary(List<UnitBlockSummary> blocks) {
    return new RentalUnitSummary(
        id, propertyId, code, unitType, location, livingArea, rentableFrom, rentableUntil, blocks);
  }
}
