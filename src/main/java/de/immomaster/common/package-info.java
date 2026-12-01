/**
 * Shared kernel: Money, DateRange, validation, error handling, ports (SettlementLock,
 * SystemParameters, TextBlocks), AuditEvent, Role.
 *
 * <p>Open module: every package of common (security, period, parameter, text, audit, ...) is usable
 * by all modules, because common is the shared kernel that "everyone may use" (overview.md §2).
 * common itself still depends on nothing.
 *
 * <p>Allowed dependencies are fixed in docs/architecture/overview.md §2. Changing them requires an
 * accepted Architecture Change Proposal.
 */
@ApplicationModule(
    displayName = "Common",
    type = ApplicationModule.Type.OPEN,
    allowedDependencies = {})
package de.immomaster.common;

import org.springframework.modulith.ApplicationModule;
