# Persons count only on apartments in the MSE and PNZ keys

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-04
- **Deciders:** Krischan (settlement lead)
- **Spec refs:** R-02, R-03, R-05, T-02, T-10

## Context
R-02/R-03 (`docs/spec/02.1.5-berechnungsregeln.md`, PDF p. 20) build one segment per lease position and condition
period and define `MSE = (AUFRUNDEN(f / 15) + Personen) × Tage_a` and `PNZ = Personen × Tage_a`. Read literally, a
lease with an apartment, a parking space and a garage counts the household's persons three times. T-02 expects
MSE 14.202 and PNZ 3.617 for 2025. Those values come from the Excel reference, which counts persons only on the
apartments ("Personen aller Wohnungen", sheet "NK Übersicht"), while Mieter4, for example, also rents parking
space 4, garage R and half of garage L. Only AWE says explicitly "nur Einheiten vom Typ Wohnung".

## Decision
For MSE and PNZ the persons of a segment count only if its rental unit is of type `APARTMENT`. Segments of other
unit types (parking space, garage, storage, other) contribute `AUFRUNDEN(f / 15) × Tage_a` to MSE (0 without
area) and nothing to PNZ. NHN, AGT and WVZ are unchanged (they depend on area or meter values only).

## Consequences
- The settlement engine reproduces T-02 and T-10 with the complete 2025 reference data, parking and garages
  included (#96, `src/test/resources/reference-2025/`).
- A lease of only a garage or parking space (no apartment) has no persons in MSE/PNZ. That matches the Excel
  solution, where such contracts carry no persons either.
- Unchanged: a lease with more than one apartment counts its persons on each apartment segment, and a share
  below 1 on an apartment still counts all persons. Neither case occurs in the reference data; a later decision
  can refine it if needed.
- The key explanation in the letters ("Personen im Haushalt × Tage") stays correct for apartments, which is
  where persons count.
