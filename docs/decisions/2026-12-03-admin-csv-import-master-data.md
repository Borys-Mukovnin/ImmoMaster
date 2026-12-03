# CSV import of master data: house numbers, existing keys, row numbers

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Lukas (admin lead for import), to be confirmed on #144
- **Spec refs:** F-83, S-04, T-27, BR-01, BR-06, BR-07

## Context
Spec 5.1 (`docs/spec/05-schnittstellen-csv.md`, PDF p. 52) lists the columns of `liegenschaften.csv`,
`einheiten.csv` and `personen.csv`. Three details are open:

1. `strasse` has no separate house number column, but `property.house_number` is required.
2. The spec doesn't say what happens to a business key (`liegenschaft_kuerzel`, `einheit_kuerzel`, `personennr`)
   that already exists.
3. T-27 (`docs/spec/07-abnahme-tests.md`) reports "einheiten.csv, Zeile 5, …" without saying whether the header is
   counted.

## Decision
1. The import splits the trailing house number off `strasse` ("Hauptstraße 12a", "Am Markt 12-14"). For a
   property, a value without a house number is an error at `strasse`. For a person the address is optional, so
   the whole value stays the street and the house number stays empty.
2. An existing key is an error at its column ("… gibt es bereits; sie wird nicht geändert."). The import never
   updates existing data. A unit may still reference an existing property.
3. Row numbers are those of the file as opened in an editor: the header is row 1, the first data row is row 2.
   Empty lines count but are skipped; a quoted value with a line break counts its lines, and the row is the
   line it starts on.

Also:
- The `typ` column takes `WOHNUNG`, `GARAGE`, `STELLPLATZ`, `SPEICHER` or `KELLER` (both `STORAGE`) and
  `SONSTIGES`, ignoring case.
- `anteil_verbrauch_heizung` is a percentage like the form (50–70, BR-07); a trailing `%` is allowed.
- Required columns and cells are the ones printed in bold in spec 5.1 (PDF p. 52; the bold is lost in the
  generated chapter): `liegenschaft_kuerzel`, `bezeichnung`, `strasse`, `plz`, `ort`; `liegenschaft_kuerzel`,
  `einheit_kuerzel`, `typ`, `lage` (+ `wohnflaeche_qm` for WOHNUNG); `personennr`, `anrede`, `vorname`,
  `nachname`. A missing optional column that a row needs (e.g. `wohnflaeche_qm`) is reported once.
- Numbers use the decimal comma only; a thousands separator ("72.500") is an error, not 72500.
- An empty `anteil_verbrauch_heizung` takes the default 70 % (E-06), like the form.
- A trailing `;` on every line (Excel export) is ignored.

## Consequences
- The import can't update existing master data. Corrections go through the forms.
- With 1, a street name that ends in a number and has no house number (rare) can't be imported for a property.
