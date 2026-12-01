package de.immomaster.masterdata;

/**
 * Type of a rental unit (F-02, glossary "Typ"). Stored by name in {@code rental_unit.unit_type}.
 */
public enum UnitType {
  APARTMENT,
  GARAGE,
  PARKING_SPACE,
  STORAGE,
  OTHER
}
