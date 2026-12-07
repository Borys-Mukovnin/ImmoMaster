# Settlement: pending resets are read from Spring Modulith's event registry, via its typed API

- **Status:** accepted
- **Type:** module
- **Date:** 2026-12-07
- **Deciders:** Borys (architecture owner), on #264 (question 2)
- **Spec refs:** F-46, 2.3.3

## Context
To refuse a release while the reset of a committed input change is still pending (decision
2026-12-07-settlement-release-during-input-change), settlement must know which publications to
`InputDataChangeListener` are not completed yet. The only record of that is Spring Modulith's event
publication registry (table `event_publication`, owned by the framework). Options on #264: raw SQL on the
table, the framework's typed repository, or not reading it at all.

## Decision
- Settlement may read the registry, **only through `org.springframework.modulith.events.core.EventPublicationRepository`**
  (`findIncompletePublications`, filtered to PUBLISHED, PROCESSING, RESUBMITTED), never by SQL on
  `event_publication`. The table layout is the framework's and may change with any Modulith upgrade.
- Only publications whose target identifier starts with `InputDataChangeListener`'s class name count, and
  only those last published within 10 minutes (`PendingInputResets.IN_FLIGHT`). FAILED ones and older
  ones (left over from a restart; outstanding events are not republished on restart) are **not** waited
  for, because they would block releases indefinitely; Modulith logs failed listeners. **Confirmed by the
  architecture owner on 2026-12-07** (open point from the spec check on #264); refusing or warning while
  such a publication exists for the property was rejected.
- The typed events are used to count only changes that can affect the period being released, the same
  sets `PeriodResetService` resets: cost data of the same property and year, master data of the same
  property, a lease change of a lease settled in the period or naming the same property, a ledger change
  of a lease settled in the period.
- The registry is read, never written, by application code. Other modules wanting the same must reference
  this decision.

## Consequences
- settlement: `PendingInputResets` depends on `EventPublicationRepository` (`spring-modulith-events-core`,
  at compile scope since the shared PR #275; the starter had it at runtime only).
- A Modulith upgrade must keep `findIncompletePublications` and the target identifiers working;
  `PeriodResetListenerTests.releaseRefusedWhileResetPending` fails if pending publications are no longer
  found.
- Tests that run a release in one rolled-back transaction see the uncommitted publications of their own
  earlier steps, whose listeners never run; they stub `PendingInputResets` (`SettlementReleaseTests`).
