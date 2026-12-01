package de.immomaster.lease;

/**
 * Rent component type (Mietbestandteil): base rent, additional rent and the three prepayments.
 * Values match the check constraint of the baseline schema.
 */
public enum RentComponentType {
  BASE_RENT,
  ADDITIONAL_RENT,
  PREPAYMENT_OPERATING,
  PREPAYMENT_HEATING,
  PREPAYMENT_UTILITIES
}
