# Settlement: an input change that commits while a release runs

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-07
- **Deciders:** Borys (architecture owner), on #264 (question 1)
- **Spec refs:** F-46, BR-08, 2.3.3

## Context
2.3.3 says every data change sets a CALCULATED period back to OPEN (`docs/spec/02.3-datenmodell.md`),
F-46 and BR-08 say a RELEASED period is locked against input changes. The reset runs after the change
commits (event listener). Two gaps follow (#264):

1. A change committed **before** the release starts, whose reset has not run yet: the release would
   freeze results from the old data.
2. A change that commits **while** the release runs: `SettlementLock.isLocked` (called by costs, lease and
   ledger) is a plain read, so the change passes BR-08 (period still CALCULATED), and the reset then finds
   the period RELEASED.

Closing gap 2 completely needs a shared per-property lock that costs, lease and ledger take on every write,
so it changes behaviour all of them rely on. That is too risky on the last implementation day of R1.

## Decision
1. **Gap 1 is closed.** A release is refused with a German message while a committed input change that may
   affect the period still waits for its reset (decision 2026-12-07-settlement-pending-resets-from-event-registry).
2. **Gap 2 is accepted for R1, and made visible where possible (best effort).** The reset waits for a
   release going on at the same moment (row lock), then leaves the RELEASED period untouched (F-46) and
   logs a **warning** naming the period. The event publication is completed normally; it does not fail and
   retry forever. An administrator can reopen and recalculate the period (F-46).
3. Serialising input changes and releases with a shared lock in `SettlementLock` (option A on #264) is the
   intended fix for **R2**.

## Consequences
- settlement only: `PeriodResetService` locks the periods still CALCULATED (`FOR UPDATE`, ID order) and
  warns about periods that became RELEASED or CLOSED meanwhile; `SettlementReleaseServiceImpl` checks
  `PendingInputResets`.
- costs, lease and ledger are unchanged.
- The window between a change passing BR-08 and the release committing stays open (milliseconds).
- The warning is **best effort, don't rely on it**: it appears only when the reset found the period still
  CALCULATED and then waited for the release. If the release has already committed when the reset looks
  for periods (the change commits after the release, or its listener runs late), the period is no
  candidate and nothing is logged. Closing this needs the shared lock of point 3.
