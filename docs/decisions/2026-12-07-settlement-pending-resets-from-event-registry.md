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
  (`findByStatus` for PUBLISHED, PROCESSING, RESUBMITTED), never by SQL on `event_publication`. The table
  layout is the framework's and may change with any Modulith upgrade.
- Only publications whose target identifier starts with `InputDataChangeListener`'s class name count, and
  only those last published within 10 minutes (`PendingInputResets.IN_FLIGHT`). Older ones are left over
  from a restart or failed and would otherwise block releases.
- The typed events are used to count only changes that can affect the period being released: same
  property (and year, for cost data). Ledger changes and lease changes without a property name only a
  lease and always count.
- The registry is read, never written, by application code. Other modules wanting the same must reference
  this decision.

## Consequences
- settlement: `PendingInputResets` depends on `EventPublicationRepository` (spring-modulith-events-core,
  already on the classpath through `spring-modulith-starter-jdbc`).
- A Modulith upgrade must keep `findByStatus` working (it is implemented by the JDBC repository since 2.x);
  `PeriodResetListenerTests.releaseRefusedWhileResetPending` fails if it no longer finds pending publications.
