package de.immomaster.masterdata;

/**
 * Published when a rental unit was created, changed or deleted, or when one of its blocks was
 * added, changed or removed (F-02), e.g. because the living area may have changed.
 *
 * @param rentalUnitId the unit; it no longer exists after a deletion
 * @param propertyId the property it belongs to
 */
public record RentalUnitChangedEvent(long rentalUnitId, long propertyId) {}
