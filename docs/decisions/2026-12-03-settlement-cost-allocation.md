# Cost allocation: heat meter key, non-allocatable cost types, blocking keys

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Krischan (settlement lead)
- **Spec refs:** R-06, R-07, R-09, R-13, F-41

## Context
R-07 says heating consumption costs are allocated "nach WVZ", but several allocation keys can use the
WVZ method (heat meters, water meters). R-06 allocates every cost item, but cost types can be
flagged as not passable to tenants (F-30). R-03 does not define the FEST method (see #90).

## Decision
- **Heating and CO2 consumption parts are allocated by the key with code `WVZ`** (Wärmeverbrauchszähler,
  reference data). Other WVZ keys are only used by the cost items that name them.
- The heating and CO2 **base parts** use the method from `HeatingCostSplit.baseCostAllocationKey`
  (AGT or NHN).
- **Cost items of non-allocatable cost types are not allocated**; the landlord bears them. They don't
  block the release.
- **FEST, and AGT without a degree-day table for the period, always block** the pre-check and the
  release, even at 0 €, until the spec defines FEST.
- The engine **collects problems instead of throwing** (`CostAllocation.problems`, German messages),
  so the pre-check (F-41) can show all of them at once. Release is allowed only without problems.
- As a safety check, Σ allocation amounts of heating items must equal
  `HeatingCostSplit.heatingAncillaryCosts`; otherwise the release is blocked.

## Consequences
- The heat meter readings must be recorded under the key `WVZ` (F-36).
- If a property needs a differently coded heat meter key, the split must carry the key code
  (change to costs' `HeatingCostSplit`).
