package de.immomaster.masterdata.internal;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PersonRepository extends JpaRepository<Person, Long> {

  /** By business key, ignoring case with the same rules as the unique index. */
  @Query("SELECT p FROM Person p WHERE lower(p.personNumber) = lower(:personNumber)")
  Optional<Person> findByPersonNumber(@Param("personNumber") String personNumber);

  /** Locks the row, so a concurrent deletion run waits and then sees the person as anonymized. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT p FROM Person p WHERE p.id = :id")
  Optional<Person> findForAnonymization(@Param("id") long id);

  /**
   * Overwrites the personal data in all revisions of a person, like {@link Person#anonymize}. Who
   * changed the person and when stays (F-81). Envers has no API for this.
   */
  @Modifying
  @Query(
      value =
          """
          UPDATE person_aud SET
            person_number = :number, last_name = :name, salutation = NULL, title = NULL,
            first_name = NULL, birth_date = NULL, phone = NULL, mobile = NULL, email = NULL,
            street = NULL, house_number = NULL, postal_code = NULL, city = NULL, iban = NULL,
            bic = NULL, direct_debit_mandate = FALSE, identity_verified_on = NULL,
            identity_verified_by = NULL
          WHERE id = :id
          """,
      nativeQuery = true)
  void anonymizeHistory(
      @Param("id") long id, @Param("number") String number, @Param("name") String name);

  /** The next generated person number; the same expression as the column default. */
  @Query(value = "SELECT 'P-' || nextval('person_number_seq')", nativeQuery = true)
  String nextPersonNumber();

  @Query(
      "SELECT p FROM Person p WHERE p.id IN :ids"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> findByIdsOrdered(@Param("ids") Collection<Long> ids);

  /**
   * Case-insensitive substring search on "first last" and "last first". {@code pattern} must be
   * escaped with {@code \} and wrapped in {@code %}; both sides are lower-cased by the database, so
   * the result does not depend on Java's and PostgreSQL's case rules agreeing.
   */
  @Query(
      "SELECT p FROM Person p WHERE p.anonymizedOn IS NULL AND ("
          + " lower(concat(coalesce(p.firstName, ''), ' ', p.lastName)) LIKE lower(:pattern)"
          + " ESCAPE '\\'"
          + " OR lower(concat(p.lastName, ' ', coalesce(p.firstName, ''))) LIKE lower(:pattern)"
          + " ESCAPE '\\')"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> searchByName(@Param("pattern") String pattern, Limit limit);

  /** One page of the person list; {@code pattern} as in {@link #searchByName}. */
  @Query(
      "SELECT p FROM Person p WHERE (:withAnonymized = true OR p.anonymizedOn IS NULL) AND ("
          + " lower(concat(coalesce(p.firstName, ''), ' ', p.lastName)) LIKE lower(:pattern)"
          + " ESCAPE '\\'"
          + " OR lower(concat(p.lastName, ' ', coalesce(p.firstName, ''))) LIKE lower(:pattern)"
          + " ESCAPE '\\'"
          + " OR lower(p.personNumber) LIKE lower(:pattern) ESCAPE '\\')")
  Page<Person> findForList(
      @Param("pattern") String pattern,
      @Param("withAnonymized") boolean withAnonymized,
      Pageable pageable);

  /**
   * Persons with an IBAN, not anonymized. IBANs are encrypted with a random IV, so the comparison
   * happens in Java after decryption.
   */
  @Query(
      "SELECT p FROM Person p WHERE p.iban IS NOT NULL AND p.anonymizedOn IS NULL"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> findAllWithIban();
}
