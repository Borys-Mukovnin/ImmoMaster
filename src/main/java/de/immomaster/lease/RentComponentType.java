package de.immomaster.lease;

/**
 * Rent component type (Mietbestandteil): base rent, additional rent and the three prepayments.
 * Values match the check constraint of the baseline schema.
 *
 * <p>The three prepayment types are fixed in Release 1, although F-11 and NF-14 ask for
 * maintainable ones: see {@code docs/decisions/2026-12-07-lease-prepayment-types-fixed-in-r1.md}.
 */
public enum RentComponentType {
  BASE_RENT,
  ADDITIONAL_RENT,
  PREPAYMENT_OPERATING,
  PREPAYMENT_HEATING,
  PREPAYMENT_UTILITIES
}
