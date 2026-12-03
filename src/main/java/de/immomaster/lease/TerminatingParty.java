package de.immomaster.lease;

/**
 * Who terminated a lease (Kündigender, F-13). Values match the check constraint of the baseline
 * schema.
 */
public enum TerminatingParty {
  TENANT,
  LANDLORD
}
