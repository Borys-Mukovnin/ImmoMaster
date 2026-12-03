# Which settlements the deadline monitoring reports

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** to be confirmed by the settlement lead (Krischan) and the reporting lead (Borys)
- **Spec refs:** F-47, E-21, T-31, R-01

## Context
E-21 (`docs/spec/01.4-fachliche-entscheidungen.md`, PDF p. 8–9): the system monitors the deadline of 12 months
after the end of the settlement period (§ 556 Abs. 3 BGB) and warns 3 months before it ends. T-31
(`docs/spec/07-abnahme-tests.md`): period 2025 not released on 01.10.2026 → alert "Abrechnungsfrist endet am
31.12.2026". The spec doesn't say which property/year combinations are monitored when no period exists, and what
happens after the deadline. #45 asks that a missing period counts too, so the alert can't be avoided by not
creating it.

## Decision
`SettlementDeadlineService.deadlines(propertyId, referenceDate)` returns:

- **Every OPEN or CALCULATED period**, with deadline = end of the period + `settlement.deadline-months` (12).
  `warning` from `settlement.deadline-warning-months` (3) before the deadline (inclusive), and still after it;
  `expired` once the reference date is after the deadline. Expired periods stay listed until released.
- **A missing period** for a calendar year (R-01) only if the year has ended, its deadline has not passed on the
  reference date, and the property (active or not) had a non-draft lease in the year. With 12 months this is
  only the previous year.
- RELEASED and CLOSED periods are not listed.

The deadline counts as met by the release, as the system can't know when the letters reach the tenants.

## Consequences
- reporting shows the alert for T-31 and the "upcoming dates" box from this list without own deadline logic.
- Years before the system was in use don't produce alerts forever. A missing year disappears from the list after
  its deadline; at that point the deadline can no longer be met anyway. An unreleased period that exists stays
  listed as expired. If the leads want missing years listed after the deadline too, a floor year (e.g. go-live)
  is needed.
- A missing period is assumed to cover the calendar year (R-01 default). A property that settles another period
  (e.g. July–June) should create its periods; otherwise the reported deadline is that of the calendar year.
