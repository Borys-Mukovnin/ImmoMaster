package de.immomaster.masterdata.internal;

import java.math.BigDecimal;

/**
 * One row of the property list (F-01, 3.5). No IBAN, so the list is the same for every role
 * (3.3.1).
 *
 * @param address "street houseNumber, postalCode city"
 * @param units number of rental units
 * @param totalLivingArea sum of the living areas of all units in m², 0 without units
 * @param active {@code false} once the property was deactivated
 */
public record PropertyListRow(
    long id,
    String code,
    String name,
    String address,
    long units,
    BigDecimal totalLivingArea,
    boolean active) {}
