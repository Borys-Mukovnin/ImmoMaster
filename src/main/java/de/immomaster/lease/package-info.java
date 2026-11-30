/**
 * Lease module (spec: Verträge): leases, condition periods, parties, deposit, occupancy (F-03, F-10
 * to F-16).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Lease",
    allowedDependencies = {"common", "masterdata"})
package de.immomaster.lease;

import org.springframework.modulith.ApplicationModule;
