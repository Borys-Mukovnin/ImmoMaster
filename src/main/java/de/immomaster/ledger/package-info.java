/**
 * Ledger module (spec: Mietkonto): monthly charges, payments, allocation, balances (F-20 to F-26).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Ledger",
    allowedDependencies = {"common", "masterdata", "lease"})
package de.immomaster.ledger;

import org.springframework.modulith.ApplicationModule;
