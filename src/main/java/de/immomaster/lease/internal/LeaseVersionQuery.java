package de.immomaster.lease.internal;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The current version of a lease, for forms that save with optimistic locking (F-85). For this
 * module's web layer only; other modules have no use for it.
 */
@Component
public class LeaseVersionQuery {

  private final LeaseRepository leases;

  LeaseVersionQuery(LeaseRepository leases) {
    this.leases = leases;
  }

  /**
   * Returns the version of a lease.
   *
   * @param leaseId the lease
   * @return its version, 0 for an unknown lease (a save then fails the version check)
   */
  @Transactional(readOnly = true)
  public long versionOf(long leaseId) {
    return leases.findById(leaseId).map(Lease::getVersion).orElse(0L);
  }
}
