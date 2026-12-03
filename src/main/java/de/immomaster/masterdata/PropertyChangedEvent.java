package de.immomaster.masterdata;

/**
 * Published when a property was created, changed, deactivated, reactivated or deleted (F-01), e.g.
 * because its heating settings may have changed.
 *
 * @param propertyId the property; it no longer exists after a deletion
 */
public record PropertyChangedEvent(long propertyId) {}
