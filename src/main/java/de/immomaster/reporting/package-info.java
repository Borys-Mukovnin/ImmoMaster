/**
 * Reporting module (spec: Berichte und Alerts): dashboard, arrears, cashflow, alerts (F-60 to
 * F-64).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Reporting",
    allowedDependencies = {"common", "masterdata", "lease", "ledger", "costs", "settlement"})
package de.immomaster.reporting;

import org.springframework.modulith.ApplicationModule;
