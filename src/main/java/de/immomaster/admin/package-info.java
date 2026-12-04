/**
 * Admin module (spec: Administration): users and roles, audit, deletion run, CSV import, parameters
 * and text blocks (F-80 to F-85).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Admin",
    allowedDependencies = {"common", "masterdata", "lease", "ledger", "settlement"})
package de.immomaster.admin;

import org.springframework.modulith.ApplicationModule;
