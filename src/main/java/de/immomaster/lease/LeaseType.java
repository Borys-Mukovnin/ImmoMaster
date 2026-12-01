package de.immomaster.lease;

/**
 * Lease type (Vertragsart): residential (Wohnraum) or garage/parking space (Garage/Stellplatz).
 * Values match the check constraint of the baseline schema.
 */
public enum LeaseType {
  RESIDENTIAL,
  GARAGE_PARKING
}
