/**
 * Settlement module (spec: Abrechnung): settlement periods, engine, release, letters (F-40 to
 * F-50).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Settlement",
    allowedDependencies = {"common", "masterdata", "lease", "ledger", "costs", "document"})
package de.immomaster.settlement;

import org.springframework.modulith.ApplicationModule;
