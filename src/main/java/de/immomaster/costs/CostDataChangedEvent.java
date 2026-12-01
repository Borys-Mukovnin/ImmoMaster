package de.immomaster.costs;

/**
 * Published after cost data of a property and settlement year changed (cost items, invoices, fuel,
 * CO2, consumption). settlement listens and resets a CALCULATED period to OPEN (spec 2.3.3). A
 * changed degree-day table applies to all properties; it publishes one event per property and per
 * settlement year from its validity year up to the next table.
 *
 * @param propertyId the property
 * @param year the settlement year whose data changed
 */
public record CostDataChangedEvent(long propertyId, int year) {}
