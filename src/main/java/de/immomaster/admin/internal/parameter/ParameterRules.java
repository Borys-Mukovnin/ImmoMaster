package de.immomaster.admin.internal.parameter;

import java.util.Map;
import java.util.Optional;

/**
 * The validation rule of every system parameter (F-84, ranges: docs/decisions/
 * 2026-12-04-admin-parameter-ranges.md). A migration that seeds a new parameter adds its rule here;
 * without a rule the parameter is shown but cannot be changed.
 */
final class ParameterRules {

  private static final Map<String, ParameterRule> RULES =
      Map.ofEntries(
          Map.entry("ledger.allocation-order", new AllocationOrderRule()),
          Map.entry("costs.co2-tiers", new Co2TiersRule()),
          Map.entry("reporting.arrears-notice-days", NumberRule.whole(0, 60, "Tage")),
          Map.entry(
              "reporting.arrears-warning-monthly-rents",
              NumberRule.decimal("0.1", "12", "Monatsmieten")),
          Map.entry("settlement.deadline-months", NumberRule.whole(1, 24, "Monate")),
          Map.entry("settlement.deadline-warning-months", NumberRule.whole(0, 12, "Monate")),
          Map.entry("lease.deposit-max-net-base-rents", NumberRule.whole(1, 12, "Nettokaltmieten")),
          Map.entry("admin.retention.person-months", NumberRule.whole(1, 120, "Monate")),
          Map.entry("admin.retention.documents-years", NumberRule.whole(1, 30, "Jahre")),
          Map.entry("admin.retention.audit-log-months", NumberRule.whole(1, 120, "Monate")),
          Map.entry("admin.retention.user-months", NumberRule.whole(1, 120, "Monate")),
          Map.entry("document.rent-cap-percent", NumberRule.decimal("0", "100", "%")));

  private ParameterRules() {}

  static Optional<ParameterRule> find(String key) {
    return Optional.ofNullable(RULES.get(key));
  }
}
