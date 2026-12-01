package de.immomaster.ledger;

/**
 * Type of a charge (Sollstellung, "Art"). The rent component types mirror lease's {@code
 * RentComponentType}; {@link #SETTLEMENT_BALANCE} is the booked settlement result (F-25). Stored by
 * name in {@code charge.charge_type}.
 */
public enum ChargeType {
  BASE_RENT,
  ADDITIONAL_RENT,
  PREPAYMENT_OPERATING,
  PREPAYMENT_HEATING,
  PREPAYMENT_UTILITIES,
  SETTLEMENT_BALANCE;

  /** Whether this is one of the prepayment types that settlement credits per E-02 (R-10). */
  public boolean isPrepayment() {
    return this == PREPAYMENT_OPERATING
        || this == PREPAYMENT_HEATING
        || this == PREPAYMENT_UTILITIES;
  }

  /** Whether this is part of the monthly gross rent (base, additional rent and prepayments). */
  public boolean isRent() {
    return this != SETTLEMENT_BALANCE;
  }
}
