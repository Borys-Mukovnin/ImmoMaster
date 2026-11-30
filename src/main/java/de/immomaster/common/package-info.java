/**
 * Shared kernel: Money, DateRange, validation, error handling, ports (SettlementLock,
 * SystemParameters, TextBlocks), AuditEvent, Role.
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Common",
    allowedDependencies = {})
package de.immomaster.common;

import org.springframework.modulith.ApplicationModule;
