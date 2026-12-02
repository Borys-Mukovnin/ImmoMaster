package de.immomaster.costs.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.type.SqlTypes;

/**
 * One month of a degree-day table (Gradtagzahl, F-37). The 12 rows of a validity year form a {@link
 * de.immomaster.costs.DegreeDayTable}.
 */
@Entity
@Table(name = "degree_day_factor")
@Audited
public class DegreeDayFactor extends CostsEntity {

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "valid_from_year", nullable = false)
  private Integer validFromYear;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "month", nullable = false)
  private Integer month;

  @Column(name = "per_mille", nullable = false, precision = 8, scale = 3)
  private BigDecimal perMille;

  protected DegreeDayFactor() {}

  /**
   * Creates a monthly value.
   *
   * @param validFromYear first year the table applies to
   * @param month 1 to 12
   * @param perMille the per-mille value, 0 to 1000
   */
  public DegreeDayFactor(int validFromYear, int month, BigDecimal perMille) {
    this.validFromYear = validFromYear;
    this.month = month;
    this.perMille = Objects.requireNonNull(perMille, "perMille");
  }

  public int getValidFromYear() {
    return validFromYear;
  }

  public int getMonth() {
    return month;
  }

  public BigDecimal getPerMille() {
    return perMille;
  }

  /**
   * Replaces the per-mille value; the sum rule (BR-07) is checked for the whole table by the
   * service.
   *
   * @param perMille the value, 0 to 1000
   */
  public void setPerMille(BigDecimal perMille) {
    this.perMille = Objects.requireNonNull(perMille, "perMille");
  }
}
