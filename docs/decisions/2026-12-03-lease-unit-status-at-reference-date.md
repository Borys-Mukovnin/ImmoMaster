# Unit status at a reference date: terminated, blocked and shares

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** to be confirmed by the lease lead (Rawand)
- **Spec refs:** F-03, E-10, F-13, 2.3.3

## Context
F-03 (`docs/spec/02.1.4-funktionen-masterdata.md`, PDF p. 14) derives the unit status "vermietet, gekündigt
(Vertragsende in der Zukunft), frei, gesperrt". 2.3.3 (`docs/spec/02.3-datenmodell.md`) defines a lease as GEKÜNDIGT
when the termination is recorded and the end is set. The spec doesn't say:
- whether a fixed-term lease (end date known from the start) counts as terminated,
- which status a unit gets that is held by a lease but blocked or outside "vermietbar ab/bis" at the same time,
- how a unit is shown whose shares add up to less than 1.

## Decision
- **Terminated** (`UnitStatus.TERMINATED`): every lease holding the unit at the reference date has a termination
  received on or before the reference date (`termination_received_on`, F-13) and an end date. The last day of the
  lease still counts. A fixed-term lease without a termination is **rented**. A lease whose termination arrives after
  the reference date is still **rented** on that date.
- **A lease wins over a block.** If a lease holds the unit, the status is rented/terminated even if a block or
  "vermietbar ab/bis" says otherwise, so the overview never hides a tenant. **Blocked** applies to units without a
  lease only.
- **Shares:** a unit held by any share is rented/terminated; the page adds "Anteil 0,5 vermietet" when the shares
  are below 1. Its vacancy share stays derived (E-10) for the settlement.
- Drafts don't count (decision 2026-12-03-lease-drafts-reserve-occupancy).

## Consequences
- The status needs the termination date, which `LeaseSummary` doesn't expose; `OccupancyOverviewService` reads it
  inside the lease module.
- reporting's occupancy widget (F-60) should use `OccupancyOverviewService` to show the same numbers.
