package de.immomaster.admin.internal.deletion;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Postponed anonymizations (F-82, UC-15 3a). */
interface DeletionPostponementRepository extends JpaRepository<DeletionPostponement, Long> {

  Optional<DeletionPostponement> findByPersonId(long personId);

  /** The postponements still in force on a day, soonest follow-up first. */
  List<DeletionPostponement> findByFollowUpDateAfterOrderByFollowUpDateAscPersonIdAsc(
      LocalDate day);

  void deleteByPersonIdIn(Collection<Long> personIds);

  /** Deletes the postponements that have run out on a day. */
  void deleteByFollowUpDateLessThanEqual(LocalDate day);
}
