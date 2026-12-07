# Release 1 does not propose former tenants for deletion whose last settlement was done outside ImmoMaster

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-07
- **Deciders:** Rawand (admin lead: deletion) chose this, see #294. Open: Krischan (settlement lead).
- **Spec refs:** E-11, F-82, spec 3.7 (Löschkonzept)

## Context
E-11 (`docs/spec/01.4-fachliche-entscheidungen.md`) makes the personal data of a former tenant due 24 months after the
later of lease end and release of the last settlement. F-82 says open periods stay untouched.

ImmoMaster only knows its own settlement periods. `SettlementService.hasOpenPeriod` treats a lease as open if no period
covers its last day, and `DueTenants` then never proposes the tenant. That includes former tenants whose last settlement
was done in Excel before go-live, so E-11 is not met for them.

## Decision
- Release 1 keeps this behaviour. A lease without a period for its last day counts as not settled.
- The gap is a known limitation and is noted in the acceptance protocol.
- A rule for settlements done outside ImmoMaster is left for Release 2 (options in #294).

## Consequences
- Nothing is anonymized too early.
- Former tenants settled in Excel are not proposed by the deletion run, so their data stays longer than E-11 allows.
  Release 1 has no function that anonymizes them.
- The `DECISION PENDING #40` comment in `SettlementServiceImpl` stays until this decision is accepted.
