package de.immomaster.masterdata;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Read access to persons (F-04) for other modules. */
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
   * Searches persons by name for party selection: case-insensitive substring match on "first last"
   * or "last first" (so a single first or last name matches too). Titles are not searched.
   * Anonymized persons are never returned.
   *
   * @param query search text; blank returns an empty list
   * @param limit maximum number of results, capped at {@link #MAX_SEARCH_RESULTS}
   * @return matches ordered by last and first name
   */
  List<PersonSummary> search(String query, int limit);
}
