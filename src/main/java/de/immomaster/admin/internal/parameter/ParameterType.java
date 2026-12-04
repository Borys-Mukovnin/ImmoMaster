package de.immomaster.admin.internal.parameter;

/** How the value of a system parameter is edited (F-84). */
public enum ParameterType {
  /** One number, whole or decimal. */
  NUMBER,
  /** The allocation order of payments (E-03). */
  ALLOCATION_ORDER,
  /** The CO2 tier table (R-09). */
  CO2_TIERS,
  /** No rule is defined for the key, so the value is only shown. */
  READ_ONLY
}
