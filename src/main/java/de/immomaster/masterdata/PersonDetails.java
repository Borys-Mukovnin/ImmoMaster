package de.immomaster.masterdata;

import java.time.LocalDate;

/**
 * A person with all fields, for editing (F-04).
 *
 * @param id the person
 * @param data the fields. The IBAN is in clear text only for ADMIN and CLERK, masked otherwise
 *     (3.3.1)
 * @param anonymizedOn when the deletion run anonymized the person (F-82), which can't be changed
 *     any more then; {@code null} if it was not
 * @param version pass it back when saving, so a change by someone else is noticed (F-85)
 */
public record PersonDetails(Long id, PersonData data, LocalDate anonymizedOn, long version) {}
