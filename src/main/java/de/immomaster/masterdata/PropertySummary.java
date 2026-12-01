package de.immomaster.masterdata;

/**
 * Read-only view of a property (Liegenschaft, F-01) for other modules.
 *
 * @param active {@code false} once the property was deactivated (F-01); deactivated properties are
 *     not offered for new leases
 */
public record PropertySummary(Long id, String name, Address address, boolean active) {}
