# Cost types cannot be deleted in R1 (including custom types)

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-02
- **Deciders:** Krischan (costs lead)
- **Spec refs:** F-30, F-31, F-81, BR-08

## Context
F-30 (`docs/spec/02.1.4-funktionen-costs.md`, PDF p. 15) describes the cost type catalog as "vorbelegt
nach § 2 BetrKV (Nr. 1–17), erweiterbar". It says custom types can be added, but not whether a cost type
(seeded or custom) can be deleted again.

Cost items (F-31) reference their cost type by foreign key, also in past and released settlement years.
Deleting a cost type would either break those references or rewrite the history of released settlements
(BR-08) and of the audit trail (F-81).

## Decision
- **No cost type can be deleted in R1**: neither the 17 seeded § 2 BetrKV types nor custom types.
  `CostTypeService` has no delete operation and the page `/costs/cost-types` offers none.
- The BetrKV number of a seeded type never changes. Name and flags ("umlagefähig", "Heizkosten") stay
  editable for ADMIN and CLERK, subject to the BR-08 lock and audited per F-81.
- A wrongly created custom type is corrected by renaming it, not by deleting it.

## Consequences
- The catalog only grows. Unused custom types stay visible.
- Cost items and released settlements always find their cost type, so history stays consistent.
- If the customer wants to remove unused types later (R2+), add a delete that is only allowed while no
  cost item references the type, or an "inaktiv" flag that hides it from new cost items. Both are additive
  and need no change to existing data.
