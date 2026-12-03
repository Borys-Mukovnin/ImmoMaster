# Lease: condition change on the day a period starts, complete values, rent per m²

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Rawand (lease lead)
- **Spec refs:** F-11, BR-04, BR-08, UC-05 (step 2)

## Context
F-11 says every change creates a new condition period "gültig ab" and the previous period ends the day
before and is kept (`docs/spec/02.1.4-funktionen-lease.md` F-11). Three points are open:

1. A change dated the day an existing period starts would create a period of zero days for the old values.
2. UC-05 step 2 says only the changed fields are entered.
3. "Miete je m²" does not say which area counts.

## Decision
1. **A change on the start day of a period corrects that period** (values and reason) instead of adding
   a new one. Its former values stay in the audit history (Envers, F-81). The first period of a lease keeps
   its start reason ("Neuvertrag"). BR-08 is checked for the corrected days as for any change.
2. **The service takes the complete new conditions.** The form is prefilled with the values in force on the
   chosen day, so the user only changes the fields that change; a prepayment left empty is removed.
3. **Base rent per m² = base rent / living area of the apartments** of the lease in the period, rounded to
   cents for display only. Without an apartment (garage lease) there is no value.

## Consequences
- `ConditionChangeService.changeConditions` (lease) and `LeaseService.conditionHistory`.
- The lease detail UI (#30, second PR) must prefill the form from the period in force.
