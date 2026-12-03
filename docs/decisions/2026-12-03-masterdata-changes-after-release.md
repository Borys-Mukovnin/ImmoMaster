# Unit and property data may change after a settlement is released

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Lukas (masterdata lead); settlement lead (Krischan) informed on #176
- **Spec refs:** BR-08, F-46, F-01, F-02

## Context
BR-08 (`docs/spec/02.1.6-geschaeftsregeln.md`, PDF p. 18–19): "Keine Änderung mit Wirkung in einer freigegebenen
oder abgeschlossenen Periode." Some masterdata values feed the settlement (`SettlementInputCollector`): the living
area and "vermietbar ab/bis" of a rental unit and the heating settings of a property. Masterdata lets users change
them even when a released or closed period is affected. F-46 names only invoices, consumption values and
retroactive lease changes, and `docs/architecture/overview.md` lists only lease, ledger and costs as users of
`SettlementLock`.

Unlike those, these masterdata fields have no validity period. A lock would freeze them for good as soon as one year
of the property is released.

## Decision
**Changes are allowed.** `PropertyService` and `RentalUnitService` do **not** call `SettlementLock` for these fields.

This complies with BR-08 because the change has no effect in a released or closed period. The results of a released
period are stored and stay as they are (decision `2026-12-03-settlement-release-and-reopen.md`). The new values are
only used for periods that are still open, or after an administrator reopens a period and it is recalculated.

No warning on the page in R1. If wanted later, a hint on the unit/property page ("Freigegebene Abrechnungen bleiben
unverändert") can be added as a separate issue.

## Consequences
- masterdata: no code change; the current behaviour of `PropertyService` (#135) and the rental unit service (#136)
  stays.
- settlement: no change. A reopened period uses the current masterdata values when it is recalculated, so a
  correction of the living area reaches a released year only through reopen and recalculation.
- Users can't see from the unit page that a released settlement used an older value; the audit log (Envers) has
  the history.
