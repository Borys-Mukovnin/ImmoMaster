# Lease number format V-<year of start>-<NNN>

- **Status:** accepted
- **Type:** module
- **Date:** 2026-12-03
- **Deciders:** Rawand (lease lead)
- **Spec refs:** F-10, UC-04, F-83

## Context
F-10 (`docs/spec/02.1.4-funktionen-lease.md`, PDF p. 13) requires an "automatische Vertragsnummer" but gives no
format. UC-04 7a (`docs/spec/02.2-use-cases.md`, PDF p. 20) shows the example `V-2025-014` for a lease that started
on 01.08.2025. Issue #28 asks to decide and document the format.

## Decision
- **Format:** `V-<year>-<NNN>`. The year is the year of the **lease start**. `NNN` is a running number per year, at
  least three digits (`V-2025-014`, `V-2025-1000`).
- **Next number:** the highest number of that year plus 1. Numbers in any other format (e.g. kept from the Excel
  solution by the CSV import, F-83) are ignored and never collide, because the column is unique.
- **Concurrency:** generated under a PostgreSQL advisory lock per year (namespace 10 001) that is held until the
  saving transaction ends, so two saves never get the same number.
- **Drafts:** a draft gets its number on its first save, because `lease.lease_number` is NOT NULL. The number never
  changes afterwards, even if the start date of the draft moves to another year.
- **Search:** case and surrounding spaces are ignored (`LeaseService.findByLeaseNumber`, F-21).

## Consequences
- Lease numbers group leases by the year they start, which matches the spec example.
- Deleted drafts leave gaps in the sequence. That is acceptable; the number is an identifier, not a counter.
- A draft whose start moves to another year keeps the old year in its number. If that bothers users, a later change
  could renumber on activation. That's additive and touches no stored active lease.
