package de.immomaster.costs;

/**
 * Published after cost data of a property and settlement year changed (cost items, invoices, fuel,
 * CO2, consumption). settlement listens and resets a CALCULATED period to OPEN (spec 2.3.3).
 * Degree-day tables apply to all properties and publish one event per affected property.
 *
 * @param propertyId the property
 * @param year the settlement year whose data changed
 */
public record CostDataChangedEvent(long propertyId, int year) {}
