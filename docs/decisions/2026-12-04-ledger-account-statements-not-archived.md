# "Kontoauszüge" in the retention table are bank statements, archived outside ImmoMaster

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-04
- **Deciders:** Borys (ledger lead), see #200
- **Spec refs:** F-82, F-23, E-11, T-24, UC-15, spec 3.7 (Löschkonzept)

## Context
The table in 3.7 (`docs/spec/03.6-performance-datenschutz-qualitaet.md`, PDF p. 37–38) keeps "Abrechnungsschreiben,
Kontoauszüge, Belege (PDF)" for 10 years in a locked archive. It doesn't say whether "Kontoauszüge" are the bank's
statements or ImmoMaster's account statement per lease (F-23). ImmoMaster shows the latter as a page and a CSV export,
but has no PDF of it. After the deletion run it no longer contains remittance text and payer IBAN
([decision](2026-12-03-ledger-payments-anonymized-with-person.md)).

## Decision
- "Kontoauszüge" means the **bank's statements**. ImmoMaster doesn't store them in R1 (the CAMT import F-24 is R2). The
  property management archives them outside ImmoMaster.
- ImmoMaster creates and archives **no PDF of the account statement per lease**.
- The confirmation dialog of the deletion run (#44) tells the administrator, in German, that account statements they
  still need must be exported **before** confirming.

## Consequences
- #44 only needs the hint in the dialog. `ledger` needs no access to `document`.
- Settlement letters are not affected: they stay in the archive (T-24).
- After a run, the account statement of an anonymized lease can only be exported without remittance text and IBAN.
