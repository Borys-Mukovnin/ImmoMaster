# Lease: how parties join, leave and change their role

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Borys (covering lease); Rawand (lease lead) informed on #31
- **Spec refs:** F-12, BR-02, BR-08, F-46, E-18

## Context
F-12 asks for "Wechsel von Vertragsparteien … mit „gültig ab/bis“, ohne neuen Vertrag". Open points:

1. BR-02 says a lease has at least one party, but not whether that holds for every day.
2. BR-08 forbids changes "mit Wirkung in einer freigegebenen oder abgeschlossenen Periode". Party changes don't
   change amounts, but they change who gets the settlement letter.
3. F-12 doesn't mention a co-tenant who becomes the main tenant.

## Decision
1. **A lease has a party on every day of its term.** If a person enters after a tenant's death (§ 563 BGB), the new
   party is added first, then the old one is ended.
2. **Party changes are checked with `SettlementLock`** for the days they affect, like condition changes. F-46 names
   "rückwirkende Vertragsänderungen" without exception.
3. **A role change is a new entry.** Adding a person who already is a party with the other role ends the old entry
   the day before. A day without a main tenant is allowed and gives a hint, not an error.
   If the old entry starts on the same day, its role is corrected, like a condition change on the day a period
   starts. An entry made by mistake can be removed; the audit log keeps it (F-81).
4. The household size is never changed (E-18); the page reminds of it for residential leases.

## Consequences
- `PartyChangeService` (lease) and the page `/leases/{id}/parties`. No migration.
- A change that reaches into a released year needs a reopening by the administrator first.
