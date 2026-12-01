package de.immomaster.lease.internal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Repository of the lease aggregate; its parts are saved and loaded only through {@link Lease}. */
public interface LeaseRepository extends JpaRepository<Lease, Long> {

  Optional<Lease> findByLeaseNumber(String leaseNumber);
}
