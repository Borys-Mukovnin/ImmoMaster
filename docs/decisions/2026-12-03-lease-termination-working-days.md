# Termination end date: 3rd working day = Mon–Sat without nationwide holidays

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Rawand (lease lead)
- **Spec refs:** F-13, 2.3.3, UC-06, § 573c Abs. 1 BGB, § 580a BGB
- **Discussion:** issue #32

## Context
F-13 (`docs/spec/02.1.4-funktionen-lease.md`, PDF p. 13) proposes the end of a lease after a termination:
received by the 3rd working day of a month, the lease ends at the end of the month after next, with longer
notice for the landlord after 5 and 8 years. The spec does not say which days are working days. The issue
pointed to the ledger due-date rule (decision 2026-11-30-ledger-due-date-working-days), which counts Monday
to Friday.

## Decision
- **Working days = Monday to Saturday**, excluding the **nationwide German public holidays** (the same list
  as the ledger). For the receipt of a termination, Saturday counts as a working day (BGH, judgment of
  27.04.2005, VIII ZR 206/04). The ledger keeps Mon–Fri for rent payments; only the weekday rule differs.
- The holiday calendar is shared: `de.immomaster.common.time.PublicHolidays` (shared PR for #32).
  State holidays are not considered in R1.
- Proposal: received on or before the 3rd working day of month M → end = last day of M+2; otherwise M+3.
  Example: received Mon 05.04.2027 (1st–3rd working days: Thu 01., Fri 02., Sat 03.04.) → 31.07.2027.
- Landlord termination of a **residential** lease: + 3 months after 5 years, + 6 months after 8 years.
  The years run from the **lease start** (taken as the handover of the dwelling) to the **day of receipt**.
  Garage/parking leases get no extension (§ 580a BGB).
- The proposal uses the statutory period of § 573c Abs. 1, not the lease's `noticePeriodMonths`, as F-13
  says. The end date is only a proposal: the user may enter another date (end ≥ start and ≥ receipt). An
  end before the proposal gives a warning, no error (e.g. a termination agreement).
- When the end moves, lease units, parties and condition periods that ran to the former end (or were
  open-ended) end with the lease, so the units are free from the next day.

## Consequences
- Proposals are reproducible without external calendars.
- If state holidays are wanted later, only `PublicHolidays` changes, for ledger and lease alike.
