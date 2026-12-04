package de.immomaster.masterdata.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.Iban;
import de.immomaster.masterdata.LetterRecipient;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonDetails;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.annotation.Validated;

/** Person lookups and maintenance (F-04). See {@link PersonService} for the rules. */
@Service
@Validated
@Transactional(readOnly = true)
class PersonServiceImpl implements PersonService {

  private static final String READ_ROLES = "hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')";
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final PersonRepository persons;
  private final EntityManager em;

  PersonServiceImpl(PersonRepository persons, EntityManager em) {
    this.persons = persons;
    this.em = em;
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
  @Transactional(propagation = Propagation.MANDATORY)
  public List<PersonSummary> lockForReference(Collection<Long> personIds) {
    if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
      throw new IllegalTransactionStateException(
          "lockForReference needs a read-write transaction (FOR SHARE)");
    }
    List<PersonSummary> result = new ArrayList<>();
    // fixed order, so two transactions locking the same persons cannot deadlock
    for (Long id : new TreeSet<>(personIds)) {
      lockAndLoad(id).ifPresent(person -> result.add(person.toSummary()));
    }
    return result;
  }

  /** Locks the row with FOR SHARE and returns its committed state, or empty if it is gone. */
  private Optional<Person> lockAndLoad(long id) {
    Person managed = em.find(Person.class, id);
    if (managed == null) {
      return Optional.empty();
    }
    try {
      // refresh, not lock: a person loaded earlier in this transaction may be stale (anonymized
      // meanwhile), and locking a stale instance would fail its version check
      em.refresh(managed, LockModeType.PESSIMISTIC_READ);
      return Optional.of(managed);
    } catch (EntityNotFoundException e) {
      em.detach(managed); // deleted meanwhile
      return Optional.empty();
    }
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

  @Override
  public Optional<PersonSummary> findByPersonNumber(String personNumber) {
    if (personNumber == null || personNumber.isBlank()) {
      return Optional.empty();
    }
    return persons.findByPersonNumber(personNumber.strip()).map(Person::toSummary);
  }

  @Override
  @PreAuthorize(READ_ROLES)
  public Optional<PersonDetails> findDetails(long personId) {
    Optional<PersonDetails> details = persons.findById(personId).map(Person::toDetails);
    return IbanPermission.granted()
        ? details
        : details.map(d ->
            new PersonDetails(d.id(), d.data().withMaskedIban(), d.anonymizedOn(), d.version()));
  }

  @Override
  public LetterRecipient letterRecipient(List<Long> personIds) {
    if (personIds.isEmpty()) {
      throw new IllegalArgumentException("a letter needs at least one recipient");
    }
    Map<Long, Person> found =
        persons.findAllById(personIds).stream()
            .collect(Collectors.toMap(Person::getId, Function.identity()));
    List<Person> recipients = personIds.stream().distinct().map(found::get).toList();
    if (recipients.contains(null)) {
      throw notFound();
    }
    List<String> addressBlock = new ArrayList<>();
    addressBlock.add(recipients.stream().map(Person::nameLine).collect(Collectors.joining(", ")));
    addressBlock.addAll(firstUsableAddress(recipients));
    return new LetterRecipient(addressBlock, LetterSalutation.of(recipients));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(PersonData data) {
    if (data.personNumber() != null) {
      requireFreeNumber(data.personNumber(), null);
    }
    Person person =
        new Person(data, data.personNumber() == null ? generateNumber() : data.personNumber());
    save(person);
    return person.getId();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(long personId, PersonData data, long expectedVersion) {
    Person person = load(personId, expectedVersion);
    if (person.isAnonymized()) {
      throw new BusinessException(
          "Die Person wurde anonymisiert und kann nicht mehr geändert werden.");
    }
    if (data.personNumber() != null) {
      requireFreeNumber(data.personNumber(), personId);
    }
    person.apply(data);
    save(person);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void delete(long personId, long expectedVersion) {
    Person person = load(personId, expectedVersion);
    try {
      persons.delete(person);
      persons.flush();
    } catch (DataIntegrityViolationException e) {
      // Lease is a higher module, so its foreign key answers the question instead of a call.
      throw new BusinessException(
          "Die Person ist Partei eines Mietvertrags und kann nicht gelöscht werden. Die Daten"
              + " ehemaliger Mieter werden nach Ablauf der Frist im Löschlauf anonymisiert.",
          e);
    }
    clearHistory(personId);
  }

  @Override
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public boolean anonymize(long personId, LocalDate anonymizedOn) {
    Objects.requireNonNull(anonymizedOn, "anonymizedOn");
    Person person = persons.findForAnonymization(personId).orElseThrow(PersonServiceImpl::notFound);
    if (person.isAnonymized()) {
      return false;
    }
    person.anonymize(anonymizedOn);
    persons.saveAndFlush(person);
    clearHistory(personId);
    return true;
  }

  /** The revision of the current change is written at commit and has no personal data any more. */
  private void clearHistory(long personId) {
    persons.anonymizeHistory(personId, Person.anonymizedNumber(personId), Person.ANONYMIZED_NAME);
  }

  /** Prefers an address with street and city, because a letter with only a city can't arrive. */
  private static List<String> firstUsableAddress(List<Person> persons) {
    List<List<String>> addresses = persons.stream().map(p -> p.address().lines()).toList();
    return addresses.stream()
        .filter(lines -> lines.size() == 2)
        .findFirst()
        .or(() -> addresses.stream().filter(lines -> !lines.isEmpty()).findFirst())
        .orElse(List.of());
  }

  private Person load(long personId, long expectedVersion) {
    Person person = persons.findById(personId).orElseThrow(PersonServiceImpl::notFound);
    if (person.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("person " + personId + " was changed meanwhile");
    }
    return person;
  }

  /** Skips numbers that the import or a user has already given to someone. */
  private String generateNumber() {
    String number;
    do {
      number = persons.nextPersonNumber();
    } while (persons.findByPersonNumber(number).isPresent());
    return number;
  }

  private void requireFreeNumber(String personNumber, Long ownId) {
    persons
        .findByPersonNumber(personNumber)
        .filter(other -> !other.getId().equals(ownId))
        .ifPresent(other -> {
          throw numberTaken(personNumber, null);
        });
  }

  private void save(Person person) {
    try {
      persons.saveAndFlush(person);
    } catch (DataIntegrityViolationException e) {
      if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("uq_person_number")) {
        // someone else took the number since the check
        throw numberTaken(person.getPersonNumber(), e);
      }
      throw e;
    }
  }

  private static BusinessException numberTaken(String personNumber, Throwable cause) {
    return new BusinessException(
        "Die Personennummer „" + personNumber + "“ ist schon an eine andere Person vergeben.",
        cause);
  }

  private static BusinessException notFound() {
    return new BusinessException("Die Person wurde nicht gefunden.");
  }

  /** User input must not act as LIKE wildcards ("%" or "_" in a name search). */
  static String escapeLike(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
