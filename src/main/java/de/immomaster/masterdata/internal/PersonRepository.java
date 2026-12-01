package de.immomaster.masterdata.internal;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PersonRepository extends JpaRepository<Person, Long> {

  @Query(
      "SELECT p FROM Person p WHERE p.id IN :ids"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> findByIdsOrdered(@Param("ids") Collection<Long> ids);

  /**
   * Case-insensitive substring search; {@code pattern} must already be lower-case, escaped with
   * {@code \} and wrapped in {@code %}.
   */
  @Query(
      "SELECT p FROM Person p WHERE p.anonymizedOn IS NULL AND ("
          + " lower(p.lastName) LIKE :pattern ESCAPE '\\'"
          + " OR lower(coalesce(p.firstName, '')) LIKE :pattern ESCAPE '\\'"
          + " OR lower(concat(coalesce(p.firstName, ''), ' ', p.lastName)) LIKE :pattern ESCAPE '\\')"
          + " ORDER BY lower(p.lastName), lower(coalesce(p.firstName, '')), p.id")
  List<Person> searchByName(@Param("pattern") String pattern, Limit limit);
}
