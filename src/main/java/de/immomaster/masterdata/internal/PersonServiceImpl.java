package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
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
    String pattern = "%" + escapeLike(query.strip().toLowerCase(Locale.GERMAN)) + "%";
    return persons.searchByName(pattern, Limit.of(Math.min(limit, MAX_SEARCH_RESULTS))).stream()
        .map(Person::toSummary)
        .toList();
  }

  /** User input must not act as LIKE wildcards ("%" or "_" in a name search). */
  static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
