/**
 * Master data module (spec: Stammdaten): properties, rental units, persons (F-01, F-02, F-04).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Master data",
    allowedDependencies = {"common"})
package de.immomaster.masterdata;

import org.springframework.modulith.ApplicationModule;
