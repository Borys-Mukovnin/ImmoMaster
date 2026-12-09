# WVZ values are only required for units with living area

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-09
- **Deciders:** Krischan (settlement lead)
- **Spec refs:** F-41, R-03, T-10, T-11

## Context
F-41 (`docs/spec/02.1.4-funktionen-settlement.md`, PDF p. 16) lists "WVZ-Werte für alle Nutzer" as a pre-check.
R-03 (`docs/spec/02.1.5-berechnungsregeln.md`, PDF p. 17) defines the WVZ key as "erfasster Verbrauchswert
(Leerstand: erfasster Wert, sonst 0)". The meter service (Messdienst) delivers values only for heated units, and the
2025 reference data (`src/test/resources/reference-2025/consumption.csv`) has WVZ values for the apartments only.
Read literally, F-41 made the pre-check block on every parking space, garage and storage room (11 errors for the
reference property in the acceptance dry run on 09.12.2026), so the clerk had to type 0 for each of them every year.

## Decision
"Alle Nutzer" in F-41 means all users (lease units and vacancies) of rental units with a living area greater than 0.
For a rental unit without living area a missing heat meter value (key `WVZ` for the heating and CO2 consumption costs)
is not a pre-check error and counts as 0 (R-03 "sonst 0"). A value that is recorded for such a unit is still used, so
no consumption is dropped silently. A missing value for a unit with living area stays a blocking error, also for
vacancy. Other keys of the WVZ method (e.g. a water meter as an own cost-item key) are not affected: every user still
needs a value, a garage with its own water meter included.

## Consequences
- The 2025 reference case passes the pre-check without values for SP1–SP6, GAR_L, GAR_R and SPEICHER; the results
  are unchanged (T-10, T-11), because the engine already treats a missing value as 0.
- The consumption entry page in `costs` may still show rows for unheated units; that is unchanged.
- A heated unit without living area (unusual) would need its value entered; the pre-check no longer reminds the
  clerk. If that case appears, a unit flag "beheizt" can refine this decision.
