package de.immomaster.masterdata;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Persons (F-04): lookups and letter addresses for other modules, and the maintenance used by the
 * person pages and the CSV import (F-83).
 *
 * <p>ADMIN and CLERK write (3.3.1).
 */
public interface PersonService {

  /** Upper bound for {@link #search(String, int)} results. */
  int MAX_SEARCH_RESULTS = 50;

  /**
   * Finds the persons with this IBAN, e.g. the payer of an incoming payment (F-21). Spaces and case
   * are ignored. Anonymized persons are never returned.
   *
   * @param iban the IBAN; blank or invalid (BR-06) returns an empty list
   * @return the matching persons, ordered by last and first name
   */
  List<PersonSummary> findByIban(String iban);

  /**
   * Finds a person by ID, including anonymized persons (needed to display historic leases).
   *
   * @return the person, or empty if no person has this ID
   */
  Optional<PersonSummary> findById(long personId);

  /**
   * Finds several persons at once, e.g. the parties of a lease. Unknown IDs are skipped.
   *
   * @return the found persons, ordered by last and first name
   */
  List<PersonSummary> findByIds(Collection<Long> personIds);

  /**
   * Locks the persons against a concurrent anonymization until the transaction ends (a share lock)
   * and returns their current, committed state, e.g. to check that none is anonymized before a
   * lease references them (F-82). Unlike {@link #findByIds}, persons already loaded in this
   * transaction are reloaded. A deletion run anonymizing one of them at the same moment either
   * waits for this transaction, or this call waits for the run and then sees the person as
   * anonymized.
   *
   * <p>Must not be used to read persons that the same transaction has changed and not yet flushed:
   * reloading discards such changes.
   *
   * @param personIds the persons; unknown IDs (also ones deleted meanwhile) are skipped
   * @return the found persons in ID order
   * @throws org.springframework.transaction.IllegalTransactionStateException if no read-write
   *     transaction is active: without one the lock would end at once, and PostgreSQL refuses the
   *     lock in a read-only transaction. For a read-only check use {@link #findByIds}.
   */
  List<PersonSummary> lockForReference(Collection<Long> personIds);

  /**
   * Searches persons by name for party selection: case-insensitive substring match on "first last"
   * or "last first" (so a single first or last name matches too). Titles are not searched.
   * Anonymized persons are never returned.
   *
   * @param query search text; blank returns an empty list
   * @param limit maximum number of results, capped at {@link #MAX_SEARCH_RESULTS}
   * @return matches ordered by last and first name
   */
  List<PersonSummary> search(String query, int limit);

  /**
   * Finds a person by the business key (Personennummer), ignoring case. Anonymized persons have
   * lost their original number (F-82).
   *
   * @param personNumber the number; surrounding spaces are ignored
   * @return the person, or empty if no person has this number
   */
  Optional<PersonSummary> findByPersonNumber(String personNumber);

  /**
   * Returns a person with all fields for editing, including anonymized persons. The IBAN is in
   * clear text only if the current user is ADMIN or CLERK; MANAGEMENT gets it masked (3.3.1).
   *
   * @return the person, or empty if no person has this ID
   */
  Optional<PersonDetails> findDetails(long personId);

  /**
   * Generates address block and salutation of one letter to one or several persons, e.g. all
   * parties of a lease (E-18, T-19).
   *
   * @param personIds the persons in the order in which the letter names them; at least one
   * @return address block and salutation
   * @throws IllegalArgumentException if no person is given
   * @throws de.immomaster.common.error.BusinessException with a German message if one of the
   *     persons does not exist, because the letter would silently miss a party
   */
  LetterRecipient letterRecipient(List<Long> personIds);

  /**
   * Creates a person. Without a person number, a unique one is generated (P-1001, P-1002, …).
   *
   * @param data the fields, validated with German field messages (BR-06, BR-11)
   * @return the ID of the new person
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the person number
   *     is taken
   */
  long create(@NotNull @Valid PersonData data);

  /**
   * Changes all fields of a person. Without a person number in the data, the current one stays.
   *
   * @param personId the person
   * @param data the new fields, validated as in {@link #create}
   * @param expectedVersion the version the user started from (F-85)
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the person does
   *     not exist or is anonymized, or the person number is taken
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     person in the meantime
   */
  void update(long personId, @NotNull @Valid PersonData data, long expectedVersion);

  /**
   * Deletes a person who is not a party of any lease (BR-10), including the personal data in the
   * change history, because the deletion run can't find it later (3.7). Former tenants are
   * anonymized by the deletion run instead ({@link #anonymize}).
   *
   * @param personId the person
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the person does
   *     not exist or is a party of a lease
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     person in the meantime
   */
  void delete(long personId, long expectedVersion);

  /**
   * Removes the personal data of a former tenant for good and records the day (F-82, E-11). The
   * last name and the person number get placeholders, everything else is emptied, also in the
   * change history. The ID stays, so leases, settlements and account statements remain linked.
   * Administrators only (spec 3.3.1, deletion run).
   *
   * <p>Does not check whether the person is due; that is the caller's job, because masterdata
   * doesn't know leases and settlements. Joins the caller's transaction, so the deletion run can
   * anonymize all or none.
   *
   * @param personId the person
   * @param anonymizedOn the day of the deletion run
   * @return true if the person was anonymized now, false if they already were (the first day is
   *     kept)
   * @throws de.immomaster.common.error.BusinessException with a German message if the person does
   *     not exist
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     person in the meantime
   */
  boolean anonymize(long personId, LocalDate anonymizedOn);
}
