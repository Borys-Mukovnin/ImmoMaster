package de.immomaster.settlement.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * Settlement line (Abrechnungsposition): the share of one party in one cost item, with the key
 * units behind it. Values stay unrounded ({@code NUMERIC(24,10)}, R-12). The cost item is
 * referenced by ID only.
 */
@Entity
@Table(name = "settlement_line")
@Audited
public class SettlementLine extends SettlementEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "party_settlement_id", nullable = false)
  private PartySettlement partySettlement;

  @Column(name = "cost_item_id", nullable = false)
  private Long costItemId;

  @Column(name = "party_units", nullable = false, precision = 24, scale = 10)
  private BigDecimal partyUnits;

  @Column(name = "total_units", nullable = false, precision = 24, scale = 10)
  private BigDecimal totalUnits;

  @Column(name = "share_amount", nullable = false, precision = 24, scale = 10)
  private BigDecimal shareAmount;

  protected SettlementLine() {}

  /**
   * Creates a line.
   *
   * @param partySettlement the party's settlement
   * @param costItemId the cost item
   * @param partyUnits the party's key units E (R-06)
   * @param totalUnits the total units G_k (R-05)
   * @param shareAmount the unrounded share in euros (R-06, R-12)
   * @throws IllegalArgumentException if units are negative or the party units exceed the total
   * @throws IllegalStateException if the period is released or closed: its results are frozen
   *     (F-46)
   */
  public SettlementLine(
      PartySettlement partySettlement,
      long costItemId,
      BigDecimal partyUnits,
      BigDecimal totalUnits,
      BigDecimal shareAmount) {
    this.partySettlement = Objects.requireNonNull(partySettlement, "partySettlement");
    if (partySettlement.getSettlementPeriod().getStatus().isLocked()) {
      throw new IllegalStateException("the results of a released period are frozen (F-46)");
    }
    this.costItemId = costItemId;
    Objects.requireNonNull(partyUnits, "partyUnits");
    Objects.requireNonNull(totalUnits, "totalUnits");
    if (partyUnits.signum() < 0 || partyUnits.compareTo(totalUnits) > 0) {
      throw new IllegalArgumentException(
          "party units must be between 0 and the total units: " + partyUnits);
    }
    this.partyUnits = partyUnits;
    this.totalUnits = totalUnits;
    this.shareAmount = Objects.requireNonNull(shareAmount, "shareAmount");
  }

  public PartySettlement getPartySettlement() {
    return partySettlement;
  }

  public Long getCostItemId() {
    return costItemId;
  }

  public BigDecimal getPartyUnits() {
    return partyUnits;
  }

  public BigDecimal getTotalUnits() {
    return totalUnits;
  }

  public BigDecimal getShareAmount() {
    return shareAmount;
  }
}
