# CSV import of leases and conditions: columns, references and dry run

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-04 (accepted 2026-12-07)
- **Deciders:** Lukas (admin import lead, see modules.md), on #145 and in the review of PR #279; proposed by Krischan
- **Spec refs:** F-83, UC-13, NF-25, BR-02, BR-03, BR-04, BR-08, BR-09, T-27

## Context
The spec lists the columns of `vertraege.csv` and `konditionen.csv` and marks required columns in bold. The bold markup
is hard to read in the PDF. Leases refer to persons and rental units by their numbers/codes. A unit code is
only unique within its property, and spec 5.1 has no property column in `vertraege.csv`. Codes like `EG_L` or `W1`
exist in almost every property. UC-13 requires a dry run that writes nothing, and the rules between leases (occupancy,
BR-03) must also hold between two leases of the same upload.

## Decision
1. **Required columns:** `vertraege.csv`: `vertragsnr`, `vertragsart`, `beginn`, `parteien`, `einheiten`.
  `konditionen.csv`: `vertragsnr`, `gueltig_ab`, `personen_haushalt`, `kaltmiete` (the lease module requires a household
  size for every condition period, BR-09). This matches the bold markup of spec 5.1 (PDF p. 52, checked by Lukas). All
  other columns are optional.
2. **Ambiguous unit code (spec interpretation):** `vertraege.csv` accepts an optional extra column
   `liegenschaft_kuerzel`. If it is set, the codes in `einheiten` are looked up in that property only, and an unknown
   property or a code that the property doesn't have is an error. If it is empty and a code exists in more than one
   property, the row is an error that names the properties and asks for the column. The import does not guess.
3. **List syntax and conveniences:** see below (parties, units, lease types); OK as proposed.
4. **Two-step check:** if a master data file has errors, leases and conditions are only checked for format and
   references. The lease rules (BR-02 to BR-04, BR-09, occupancy) are checked once the master data is free of errors.
   Spec 5.1 asks for "vollständige Validierung"; this is OK for R1 because the page says so.
5. **No lease updates:** importing a lease number that already exists is an error ("Vertragsnummer … schon vergeben").
   The import never updates leases or condition periods; OK for R1. So for `vertraege.csv` and `konditionen.csv`
   every record is counted as new.

Details:
- **Parties:** `parteien` lists person numbers separated by `|`. The first person is the main tenant, the others are
  co-tenants.
- **Units:** `einheiten` lists `Kürzel[:Anteil]` separated by `|`. The share may be a decimal (`0,5`) or a
  percentage (`50 %`). `zusatzmiete` in `konditionen.csv` lists `Kürzel:Betrag` for the lease's own units.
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
- Dry run and import show per file how many records are new, updated and unchanged, like the master data import
  (decision `2026-12-03-admin-csv-import-master-data.md`, point 2).
- Amounts larger than `NUMERIC(14,2)` holds (999999999999,99) are a row/column error, not a database error on write.
