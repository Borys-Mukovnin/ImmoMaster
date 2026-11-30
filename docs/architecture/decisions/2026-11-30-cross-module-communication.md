# Cross-module communication: calls down, events up, ports in common

- **Status:** accepted
- **Type:** architecture
- **Date:** 2026-11-30
- **Deciders:** team
- **Spec refs:** F-03, F-25, F-43, F-46, F-81, F-84, 2.3.3

## Context
Several requirements cross module borders in both directions and would create dependency cycles:
- settlement needs ledger prepayments (F-43) and books results into the ledger (F-25);
- lease/costs/ledger must reject changes inside a released settlement period (F-46);
- any data change resets a CALCULATED period to OPEN (2.3.3);
- system parameters/text blocks (F-84, admin) are needed by lower modules;
- the occupancy status overview F-03 (spec module stammdaten) needs lease data.

## Decision
1. **Higher → lower:** synchronous call to the lower module's public service.
   settlement calls ledger for F-43 and F-25, so ledger never depends on settlement.
2. **Lower → higher notification:** domain events published by the lower module (`*Event` records in its
   top-level package), consumed with `@ApplicationModuleListener` (after commit).
3. **Lower → higher question:** port interface in `common`, implemented by the higher module:
   `SettlementLock` (settlement), `SystemParameters` and `TextBlocks` (admin). Audit entries are published
   as `common.audit.AuditEvent` and persisted by admin.
4. **F-03 is implemented in `lease`** (which owns "Belegung" per 2.1.3), under the URL
   `/properties/{id}/occupancy`. masterdata stays free of lease dependencies.
5. No JPA associations across modules; IDs only. DB foreign keys across modules are allowed.

## Consequences
- No cycles; Modulith verification stays green.
- Adding a port is a `shared:` change (leads of the affected modules). Changing the dependency table or an existing port needs an accepted ACP.
- Event consumers must be idempotent (events may be re-delivered via the Modulith event registry).
