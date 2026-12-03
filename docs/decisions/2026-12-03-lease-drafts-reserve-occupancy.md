# Lease drafts reserve their units in the occupancy check, but are not usage

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Rawand (lease lead)
- **Spec refs:** F-10, F-16, BR-03, E-10, 2.3.3

## Context
F-16 / BR-03 (`docs/spec/02.1.4-funktionen-lease.md`, PDF p. 13; `docs/spec/02.1.6-geschaeftsregeln.md`)
limit the sum of shares of **active** lease units per unit and day to 1. The lease status model (2.3.3)
starts with ENTWURF, and the wizard mockup (figure 9) has "Entwurf speichern", so drafts with lease units
are stored. The spec doesn't say whether a draft counts as active for the occupancy check.

The database safety net `ex_lease_unit_full_share_overlap` (lease baseline migration) rejects overlapping
full shares of the same unit. It sits on `lease_unit`, and the draft flag is on `lease`, so it can't skip
drafts.

## Decision
- **Occupancy check (`OccupancyService.checkOccupancy`): drafts count.** A draft reserves its units. The
  hint names it as "Vertragsentwurf V-…" so the user can finish or delete the stale draft.
- **Usage segments (`OccupancyService.usageSegments`): drafts don't count.** A draft isn't in use and
  creates no charges (same as `LeaseService`), so its days are vacancy for F-03 and the settlement engine.
- A lease unit occupies a rental unit only within its lease's term, so a terminated lease frees its units
  from the day after its end date, even if the lease unit itself has no end date.

## Consequences
- The service check and the DB constraint agree, so a user never sees the technical constraint error
  instead of the German hint.
- An abandoned draft blocks its unit until someone deletes or completes it. Handle that in the lease list
  (drafts are visible there), not by relaxing the check.
- If drafts should stop reserving units later, the exclusion constraint has to move to a column on
  `lease_unit` (e.g. a copied draft flag). That's an additive migration in the lease module.
