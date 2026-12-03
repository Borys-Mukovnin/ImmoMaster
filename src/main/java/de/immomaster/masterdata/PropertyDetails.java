package de.immomaster.masterdata;

/**
 * A property with all its fields, for editing (F-01).
 *
 * @param id the property
 * @param data the fields. The IBAN is in clear text only for ADMIN and CLERK, masked otherwise
 *     (3.3.1)
 * @param active {@code false} once the property was deactivated
 * @param version pass it back when saving, so a change by someone else is noticed (F-85)
 */
public record PropertyDetails(Long id, PropertyData data, boolean active, long version) {}
