/**
 * Costs module (spec: Kosten und Heizung): cost types and items, invoices, fuel, CO2, consumption,
 * degree days (F-30 to F-37).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Costs",
    allowedDependencies = {"common", "masterdata", "lease"})
package de.immomaster.costs;

import org.springframework.modulith.ApplicationModule;
