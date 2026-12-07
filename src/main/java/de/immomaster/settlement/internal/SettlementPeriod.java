package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.type.SqlTypes;

/**
 * Settlement period (Abrechnungsperiode, F-40) of a property and year; aggregate root of a
 * settlement. The property is referenced by ID only. Status changes are guarded by the settlement
 * services; this entity only enforces the invariants of its own fields.
 */
@Entity
@Table(name = "settlement_period")
@Audited
public class SettlementPeriod extends SettlementEntity {

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "year", nullable = false)
  private Integer year;

  @Column(name = "period_start", nullable = false)
  private LocalDate periodStart;

  @Column(name = "period_end", nullable = false)
  private LocalDate periodEnd;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private SettlementStatus status = SettlementStatus.OPEN;

  @Column(name = "released_at")
  private Instant releasedAt;

  @Column(name = "released_by", length = 100)
  private String releasedBy;

  @Column(name = "release_number", nullable = false)
  private int releaseNumber;

  @Column(name = "control_totals_passed", nullable = false)
  private boolean controlTotalsPassed;

  /** Totals and control totals of the current calculation (F-44, R-13); null while OPEN. */
  @Embedded private CalculationTotals calculationTotals;

  /** False while OPEN and for periods calculated before the split was stored. */
  @Column(name = "co2_split_recorded", nullable = false)
  private boolean co2SplitRecorded;

  /** The CO2 split of the current calculation (R-09); null without CO2 costs. */
  @Embedded private StoredCo2Split co2Split;

  /** False while OPEN and for periods calculated before the split was stored. */
  @Column(name = "heating_split_recorded", nullable = false)
  private boolean heatingSplitRecorded;

  /** The heating cost split of the current calculation (R-07); null without heating costs. */
  @Embedded private StoredHeatingSplit heatingSplit;

  /** Confirmed pre-check warning keys (F-41), one per line, sorted; null if none. */
  @Column(name = "precheck_confirmed_warnings")
  private String precheckConfirmedWarnings;

  @Column(name = "precheck_confirmed_by", length = 100)
  private String precheckConfirmedBy;

  @Column(name = "precheck_confirmed_at")
  private Instant precheckConfirmedAt;

  protected SettlementPeriod() {}

  /**
   * Creates an OPEN period.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param period the settlement period, a closed range (default: the calendar year, R-01)
   * @throws IllegalArgumentException if the period is open-ended
   */
  public SettlementPeriod(long propertyId, int year, DateRange period) {
    Objects.requireNonNull(period, "period");
    if (period.isOpen()) {
      throw new IllegalArgumentException("settlement period needs an end date");
    }
    this.propertyId = propertyId;
    this.year = year;
    this.periodStart = period.start();
    this.periodEnd = period.end();
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public int getYear() {
    return year;
  }

  /**
   * Returns the settlement period P.
   *
   * @return a closed range
   */
  public DateRange getPeriod() {
    return DateRange.of(periodStart, periodEnd);
  }

  public SettlementStatus getStatus() {
    return status;
  }

  /**
   * Sets the status. Allowed transitions are checked by the settlement services; a release must go
   * through {@link #markReleased} so the release number moves with it. Back to OPEN, the control
   * totals of the discarded calculation no longer apply.
   *
   * @param status the new status, not RELEASED
   * @throws IllegalArgumentException for RELEASED
   */
  public void setStatus(SettlementStatus status) {
    Objects.requireNonNull(status, "status");
    if (status == SettlementStatus.RELEASED) {
      throw new IllegalArgumentException("use markReleased to release a period");
    }
    if (status == SettlementStatus.OPEN) {
      controlTotalsPassed = false;
      calculationTotals = null;
      co2SplitRecorded = false;
      co2Split = null;
      heatingSplitRecorded = false;
      heatingSplit = null;
    }
    this.status = status;
  }

  /**
   * Returns whether the control totals (R-13) of the current calculation are met. Only then can the
   * period be released (UC-10 4b).
   *
   * @return false while the period is OPEN or the last calculation violated a control total
   */
  public boolean isControlTotalsPassed() {
    return controlTotalsPassed;
  }

  /**
   * Records the outcome of the control totals (R-13) of a calculation.
   *
   * @param passed whether all control totals are met
   * @throws IllegalStateException unless the period is CALCULATED
   */
  public void recordControlTotals(boolean passed) {
    if (status != SettlementStatus.CALCULATED) {
      throw new IllegalStateException("control totals belong to a calculation, status " + status);
    }
    this.controlTotalsPassed = passed;
  }

  /**
   * Records the totals and control totals of a calculation for the result overview (F-44).
   *
   * @param totals the totals of the run
   * @throws IllegalStateException unless the period is CALCULATED
   */
  public void recordCalculationTotals(CalculationTotals totals) {
    if (status != SettlementStatus.CALCULATED) {
      throw new IllegalStateException("totals belong to a calculation, status " + status);
    }
    this.calculationTotals = totals;
  }

  /** The totals of the current calculation, or null while the period is OPEN. */
  public CalculationTotals getCalculationTotals() {
    return calculationTotals;
  }

  /**
   * Records the CO2 split of a calculation, so letters show it even if the tiers change (R-09).
   *
   * @param split the split, or null if the period has no CO2 costs
   * @throws IllegalStateException unless the period is CALCULATED
   */
  public void recordCo2Split(Co2CostSplit split) {
    if (status != SettlementStatus.CALCULATED) {
      throw new IllegalStateException("the CO2 split belongs to a calculation, status " + status);
    }
    this.co2SplitRecorded = true;
    this.co2Split = split == null ? null : StoredCo2Split.of(split);
  }

  /**
   * Returns whether the CO2 split of the calculation is known. If not, {@link #getCo2Split} says
   * nothing about the period.
   *
   * @return false while OPEN and for periods calculated before the split was stored
   */
  public boolean isCo2SplitRecorded() {
    return co2SplitRecorded;
  }

  /**
   * Returns the CO2 split the period was calculated with.
   *
   * @return the split, empty without CO2 costs or if it was not recorded
   */
  public Optional<Co2CostSplit> getCo2Split() {
    return Optional.ofNullable(co2Split).map(s -> s.toSplit(propertyId, year));
  }

  /**
   * Records the heating cost split of a calculation, so letters and the result overview show it
   * even if the property's heating settings or the heating costs change (R-07, F-46).
   *
   * @param split the split, or null if the period has no heating costs
   * @throws IllegalStateException unless the period is CALCULATED
   */
  public void recordHeatingSplit(HeatingCostSplit split) {
    if (status != SettlementStatus.CALCULATED) {
      throw new IllegalStateException(
          "the heating split belongs to a calculation, status " + status);
    }
    this.heatingSplitRecorded = true;
    this.heatingSplit = split == null ? null : StoredHeatingSplit.of(split);
  }

  /**
   * Returns whether the heating cost split of the calculation is known. If not, {@link
   * #getHeatingSplit} says nothing about the period.
   *
   * @return false while OPEN and for periods calculated before the split was stored
   */
  public boolean isHeatingSplitRecorded() {
    return heatingSplitRecorded;
  }

  /**
   * Returns the heating cost split the period was calculated with.
   *
   * @return the split, empty without heating costs or if it was not recorded
   */
  public Optional<HeatingCostSplit> getHeatingSplit() {
    return Optional.ofNullable(heatingSplit).map(s -> s.toSplit(propertyId, year));
  }

  public Instant getReleasedAt() {
    return releasedAt;
  }

  public String getReleasedBy() {
    return releasedBy;
  }

  /**
   * Returns how often the period was released (0 = never). Used as idempotency key of the ledger
   * booking (F-25) and as version of the letters (F-46).
   *
   * @return the release number
   */
  public int getReleaseNumber() {
    return releaseNumber;
  }

  /**
   * Records a release: status RELEASED, time and user, next release number.
   *
   * @param at when the period was released
   * @param by login of the releasing user
   * @return the new release number
   * @throws IllegalStateException unless the period is CALCULATED with passed control totals, so a
   *     period can never get a second release number (idempotency key, letter version) without
   *     being recalculated
   */
  public int markReleased(Instant at, String by) {
    if (status != SettlementStatus.CALCULATED) {
      throw new IllegalStateException("only a CALCULATED period can be released, not " + status);
    }
    if (!controlTotalsPassed) {
      throw new IllegalStateException("control totals (R-13) are not met");
    }
    this.status = SettlementStatus.RELEASED;
    this.releasedAt = Objects.requireNonNull(at, "at");
    this.releasedBy = Objects.requireNonNull(by, "by");
    this.releaseNumber++;
    return releaseNumber;
  }

  /**
   * Returns the pre-check warnings the user confirmed (F-41).
   *
   * @return the confirmed warning keys, sorted; empty if none
   */
  public SortedSet<String> getPrecheckConfirmedWarnings() {
    SortedSet<String> keys = new TreeSet<>();
    if (precheckConfirmedWarnings != null) {
      precheckConfirmedWarnings.lines().filter(k -> !k.isBlank()).forEach(keys::add);
    }
    return keys;
  }

  public String getPrecheckConfirmedBy() {
    return precheckConfirmedBy;
  }

  public Instant getPrecheckConfirmedAt() {
    return precheckConfirmedAt;
  }

  /**
   * Replaces the confirmed pre-check warnings (F-41).
   *
   * @param warningKeys the confirmed warning keys; empty removes all confirmations
   * @param at when the user confirmed
   * @param by login of the user
   * @throws IllegalStateException if the period is locked (F-46)
   * @throws IllegalArgumentException if a key is blank or contains a line break
   */
  public void confirmPrecheckWarnings(Set<String> warningKeys, Instant at, String by) {
    if (status.isLocked()) {
      throw new IllegalStateException("period is locked, status " + status);
    }
    SortedSet<String> keys = new TreeSet<>(warningKeys);
    for (String key : keys) {
      if (key.isBlank() || key.lines().count() != 1) {
        throw new IllegalArgumentException("invalid warning key: " + key);
      }
    }
    this.precheckConfirmedWarnings = keys.isEmpty() ? null : String.join("\n", keys);
    this.precheckConfirmedAt = Objects.requireNonNull(at, "at");
    this.precheckConfirmedBy = Objects.requireNonNull(by, "by");
  }
}
