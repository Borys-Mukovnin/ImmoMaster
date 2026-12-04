# CSV import of leases and conditions: columns, references and dry run

- **Status:** proposed (waiting for the admin lead, see #145)
- **Type:** spec
- **Date:** 2026-12-04
- **Deciders:** proposed by Krischan under #145; needs the OK of Rawand (admin lead)
- **Spec refs:** F-83, UC-13, NF-25, BR-02, BR-03, BR-04, BR-08, BR-09, T-27

## Context
The spec lists the columns of `vertraege.csv` and `konditionen.csv` and marks required columns in bold. The bold markup
could not be read reliably from the PDF. Leases refer to persons and rental units by their numbers/codes. A unit code is
only unique within its property, and `vertraege.csv` has no property column. UC-13 requires a dry run that writes
nothing, and the rules between leases (occupancy, BR-03) must also hold between two leases of the same upload.

## Decision
- **Required columns:** `vertraege.csv`: `vertragsnr`, `vertragsart`, `beginn`, `parteien`, `einheiten`.
  `konditionen.csv`: `vertragsnr`, `gueltig_ab`, `personen_haushalt`, `kaltmiete` (the lease module requires a household size for every condition period, BR-09). All other columns are optional. If the team reads the
  bold markup differently, only `CsvFile` needs to change.
- **Parties:** `parteien` lists person numbers separated by `|`. The first person is the main tenant, the others are
  co-tenants.
- **Units:** `einheiten` lists `Kürzel[:Anteil]` separated by `|`. The share may be a decimal (`0,5`) or a
  percentage (`50 %`). `zusatzmiete` in `konditionen.csv` lists `Kürzel:Betrag` for the lease's own units.
- **Ambiguous unit code:** if a code exists in more than one property, the row is an error and names the properties.
  The import does not guess. The user must give the units unique codes.
- **Lease types:** `WOHNRAUM` is a residential lease; `GARAGE`, `STELLPLATZ` and `GARAGE/STELLPLATZ` are a
  garage/parking lease.
- **`konditionen.csv` needs `vertraege.csv`:** conditions are only imported together with their leases (one import
  call creates a lease with all its condition periods).
- **Dry run:** the check runs the real import in its own transaction that is always rolled back. This way every rule of
  the lease module, including occupancy between leases of the same upload, is checked exactly as on import. The import
  repeats all checks and is all or nothing.
- **Uploaded files** stay only in the HTTP session between the check and the import or cancel. They are never logged
  or stored.

## Consequences
- Payments (`zahlungen.csv`) are not part of this decision.
- NF-25 (1,000 records incl. dry run ≤ 60 s) depends mostly on the per-lease checks of the lease module. The import
  flushes and clears the persistence context in batches to stay linear.
- Conveniences beyond the spec: shares as percentage (`50 %`), amounts with a trailing `€`, `GARAGE` and `STELLPLATZ`
  as aliases of `GARAGE/STELLPLATZ`. Prepayments must not be negative and are reported in their own column.
- If the master data files have errors, leases and conditions are only checked for format and references. The page
  says that the lease rules (BR-02…BR-04, BR-09, occupancy) are checked once the master data is free of errors.
