package de.immomaster.lease;

/**
 * A party of a new lease (Vertragspartei, F-10).
 *
 * @param personId the person (masterdata)
 * @param role main tenant or co-tenant
 */
public record LeasePartyData(Long personId, PartyRole role) {}
