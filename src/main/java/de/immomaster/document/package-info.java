/**
 * Document module (spec: Dokumente): PDF rendering and storage (F-45 rendering; R2/R3: F-70 to
 * F-75).
 *
 * <p>Public API = this package; sub-packages are internal. Allowed dependencies are fixed in
 * docs/architecture/overview.md §2. Changing them requires an accepted Architecture Change
 * Proposal.
 */
@ApplicationModule(
    displayName = "Document",
    allowedDependencies = {"common"})
package de.immomaster.document;

import org.springframework.modulith.ApplicationModule;
