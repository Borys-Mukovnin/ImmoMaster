package de.immomaster.lease.internal;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository of the lease aggregate; its parts are saved and loaded only through {@link Lease}. */
public interface LeaseRepository extends JpaRepository<Lease, Long> {

  Optional<Lease> findByLeaseNumber(String leaseNumber);

  /**
   * Loads a lease for a change to it or any of its parts (F-85): its version is raised on commit
   * even if only a part changed, so concurrent changes to the same lease conflict.
   *
   * <p>Not for services that return the new version to a form: the raise happens at commit, after
   * any flush, so {@code getVersion()} is one too low then. Those lock with {@code
   * PESSIMISTIC_FORCE_INCREMENT} instead (see {@link Lease}).
   */
  @Lock(LockModeType.OPTIMISTIC_FORCE_INCREMENT)
  @Query("SELECT l FROM Lease l WHERE l.id = :id")
  Optional<Lease> findForChangeById(@Param("id") Long id);
}
