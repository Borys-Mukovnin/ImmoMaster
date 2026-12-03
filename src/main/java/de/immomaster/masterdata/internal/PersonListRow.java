package de.immomaster.masterdata.internal;

/**
 * One row of the person list. No IBAN, so the list is the same for every role (3.3.1).
 *
 * @param name "last name, first name", so the order of the list is visible
 * @param phone the phone number, or the mobile number if there is none
 */
public record PersonListRow(
    long id,
    String personNumber,
    String name,
    String city,
    String phone,
    String email,
    boolean anonymized) {}
