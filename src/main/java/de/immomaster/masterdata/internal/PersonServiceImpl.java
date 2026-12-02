package de.immomaster.masterdata.internal;

import de.immomaster.common.iban.Iban;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class PersonServiceImpl implements PersonService {

  private final PersonRepository persons;

  PersonServiceImpl(PersonRepository persons) {
    this.persons = persons;
  }

  @Override
  public Optional<PersonSummary> findById(long personId) {
    return persons.findById(personId).map(Person::toSummary);
  }

  @Override
  public List<PersonSummary> findByIds(Collection<Long> personIds) {
    if (personIds.isEmpty()) {
      return List.of();
    }
    return persons.findByIdsOrdered(personIds).stream().map(Person::toSummary).toList();
  }

  @Override
  public List<PersonSummary> search(String query, int limit) {
    if (query == null || query.isBlank() || limit <= 0) {
      return List.of();
    }
    String pattern = "%" + escapeLike(query.strip()) + "%";
    return persons.searchByName(pattern, Limit.of(Math.min(limit, MAX_SEARCH_RESULTS))).stream()
        .map(Person::toSummary)
        .toList();
  }

  /**
   * Decrypts and compares in memory: fine for R1 volumes (NF-01). With many persons, a blind index
   * column (HMAC of the normalized IBAN) can replace the scan without changing the API.
   */
  @Override
  public List<PersonSummary> findByIban(String iban) {
    if (!Iban.isValid(iban)) {
      return List.of();
    }
    String wanted = Iban.normalize(iban);
    return persons.findAllWithIban().stream()
        .filter(p -> wanted.equals(Iban.normalize(p.getIban())))
        .map(Person::toSummary)
        .toList();
  }

  /** User input must not act as LIKE wildcards ("%" or "_" in a name search). */
  static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
