# Letter salutation without "Frau"/"Herr", and person numbers

- **Status:** proposed
- **Type:** module
- **Date:** 2026-12-03
- **Deciders:** to be confirmed by the masterdata lead (Borys while Lukas is absent)
- **Spec refs:** F-04, E-18, T-13, T-19, F-83

## Context
F-04 (`docs/spec/02.1.4-funktionen-masterdata.md`, PDF p. 14) wants letter salutation and address block to be
generated. The spec only shows "Sehr geehrte Frau …" and "Sehr geehrter Herr …" (T-13, T-19, PDF p. 54–56). It
doesn't say what happens if the salutation (Anrede) is empty or something else, e.g. for a company.

The CSV import (`docs/spec/05-schnittstellen-csv.md`, PDF p. 52) refers to persons by `personennr`, without a format.

## Decision
- **"Frau" / "Herr"** (ignoring case): "Sehr geehrte Frau Dr. Muster," / "Sehr geehrter Herr Muster,". The title is
  included, the first name is not.
- **Everything else:** "Guten Tag Kim Muster,": title, first and last name, no salutation.
- **Several persons:** joined by commas in the order given by the caller; only the first letter of the whole line is
  upper case.
- **Address block for several persons:** all names in one line, then the address of the first person with street
  and city.
- **Person number:** the import may give any text of up to 30 characters without `|` and `;`, because those separate
  values in the CSV files. Otherwise it is generated as `P-<number>`, starting at 1001. Numbers that are already taken
  are skipped.

## Consequences
- Nobody is addressed with a guessed gender.
- Settlement letters (#99) use `PersonService.letterRecipient(…)` and don't build names on their own.
