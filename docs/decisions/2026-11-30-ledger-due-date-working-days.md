# Due date of monthly charges: 3rd working day = Mon–Fri without nationwide holidays

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-11-30
- **Deciders:** Borys (ledger lead)
- **Spec refs:** F-20, E-23, § 556b Abs. 1 BGB

## Context
F-20 (`docs/spec/02.1.4-funktionen-ledger.md`, PDF p. 15) says monthly charges are "fällig am 3. Werktag
nach § 556b BGB", but the spec doesn't define which days count as working days. The due date drives
arrears (R-14) and the arrears alerts (E-23: notice after due date + 5 days), so it must be deterministic.

## Decision
- **Working days = Monday to Friday**, excluding **nationwide German public holidays** (Neujahr, Karfreitag,
  Ostermontag, Tag der Arbeit, Christi Himmelfahrt, Pfingstmontag, Tag der Deutschen Einheit,
  1. und 2. Weihnachtstag).
- **Saturday is not a working day** for rent payments (BGH, judgment of 13.07.2010, VIII ZR 129/09).
- State-specific holidays are **not** considered in R1.
- Due date of a monthly charge = the 3rd working day of its month.
  Example: January 2026 → 06.01.2026 (01.01. holiday, 02.01. Fri, 05.01. Mon, 06.01. Tue).
- The holiday calculation (incl. movable Easter-based holidays) lives in the ledger module. If another
  module needs it later, it moves to `common` via a `shared:` PR.

## Consequences
- Due dates are reproducible in tests without external calendars.
- If the customer wants state holidays (e.g. NRW: Fronleichnam, Allerheiligen), only the holiday list changes.
