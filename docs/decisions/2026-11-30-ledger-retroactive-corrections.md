# Retroactive lease changes produce correction charges, never edits

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-11-30
- **Deciders:** Borys (ledger lead)
- **Spec refs:** F-11, F-20, F-25, F-46, F-81, BR-08, BR-09, 2.3 (Sollstellung: Herkunft "Korrektur")

## Context
Condition periods can be entered retroactively (F-11), e.g. a rent increase from 01.11. entered in
December, after the November and December charges already exist. The spec doesn't say whether existing
charges are changed. The data model already knows the charge origin "Korrektur" (2.3), BR-09 allows
negative amounts for correction bookings, and audit/traceability are required (F-81, 3.8).

## Decision
- Charges with origin MONTHLY are **never modified or deleted** after creation.
- When a lease change affects months that already have charges, the ledger computes the target amount per
  (month, component) and books the **difference** as a new charge with origin **CORRECTION** (positive or
  negative).
- The same mechanism reverses settlement bookings after a reopen/re-release (F-25, F-46).
- Corrections inside a released settlement period are not created. Lease already rejects such changes
  (BR-08), and the ledger checks `SettlementLock` as a safety net.
- Correction processing is idempotent (target vs. sum of existing lines), so re-delivered events are harmless.

## Consequences
- The account statement shows the full history (original charge + correction), which the customer can trace.
- Payments are re-allocated after corrections (F-22).
- Slightly more lines in the statement than with in-place edits. The statement UI should group corrections
  under their month.
