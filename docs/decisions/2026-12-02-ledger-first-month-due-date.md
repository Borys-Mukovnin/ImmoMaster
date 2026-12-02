# Ledger: due date of the first month when a lease starts mid-month

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-02
- **Deciders:** Borys (ledger lead), open point of #11
- **Spec refs:** F-20, R-10, E-23; [2026-11-30-ledger-due-date-working-days](2026-11-30-ledger-due-date-working-days.md)

## Context
Monthly charges are due on the 3rd working day of their month. A lease that starts after that day (e.g. on
15.03.) would owe its first, prorated charges before it began. The working-days decision doesn't cover this.

## Decision
- If a lease starts **after** the 3rd working day of its first month, that month's charges are due on the
  **first working day on or after the lease start**. Otherwise the 3rd working day applies as usual.
- Same working-day rules as the existing decision (Mon–Fri, no nationwide holidays, Saturday is not a
  working day). Example: start Saturday 15.03.2025 → due Monday 17.03.2025.

## Consequences
- No charge is ever due before the lease begins, and no due date falls on a weekend or holiday, so the
  E-23 arrears tiers (due date + 5 days) start from a real working day.
- Consistent with corrections, which are due no earlier than they are booked
  ([2026-12-01-ledger-negative-charges-and-reference-date](2026-12-01-ledger-negative-charges-and-reference-date.md)).
