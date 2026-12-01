package de.immomaster.lease;

/**
 * Role of a lease party (Hauptmieter / Mitmieter). Values match the check constraint of the
 * baseline schema.
 */
public enum PartyRole {
  MAIN_TENANT,
  CO_TENANT
}
