package de.immomaster.admin.internal.deletion;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Deletion runs (F-82). */
interface DeletionRunRepository extends JpaRepository<DeletionRun, Long> {

  Optional<DeletionRun> findFirstByStatusOrderByIdDesc(DeletionRunStatus status);

  List<DeletionRun> findByStatusNotOrderByDetectedAtDescIdDesc(DeletionRunStatus status);

  /** Waits for other transactions with the same keys; released at the end of the transaction. */
  @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(:namespace, :key)", nativeQuery = true)
  int lock(int namespace, int key);
}
