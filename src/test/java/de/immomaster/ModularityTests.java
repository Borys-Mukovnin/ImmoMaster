package de.immomaster;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Enforces the module boundaries from docs/architecture/overview.md §2. Never weaken or skip this
 * test; changing the rules requires an accepted Architecture Change Proposal.
 */
class ModularityTests {

  static final ApplicationModules MODULES = ApplicationModules.of(ImmoMasterApplication.class);

  @Test
  @DisplayName("Modules only use allowed dependencies and public APIs, without cycles")
  void verifiesModuleBoundaries() {
    MODULES.verify();
  }
}
