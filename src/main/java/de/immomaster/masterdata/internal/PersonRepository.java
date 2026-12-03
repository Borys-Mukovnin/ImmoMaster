package de.immomaster.masterdata.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PersonRepository extends JpaRepository<Person, Long> {

  /** By business key, ignoring case with the same rules as the unique index. */
  @Query("SELECT p FROM Person p WHERE lower(p.personNumber) = lower(:personNumber)")
  Optional<Person> findByPersonNumber(@Param("personNumber") String personNumber);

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

  /**
   * Persons with an IBAN, not anonymized. IBANs are encrypted with a random IV, so the comparison
   * happens in Java after decryption.
   */
  @Query(
      "SELECT p FROM Person p WHERE p.iban IS NOT NULL AND p.anonymizedOn IS NULL"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> findAllWithIban();
}
