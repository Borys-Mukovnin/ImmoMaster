# Monthly charges start with a cut-over month

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Borys (ledger lead; delegated to the recommendation of their Claude Code session, see #188)
- **Spec refs:** F-20, F-83, E-20, S-04, T-09, spec 5.1, 6.3

## Context
F-20 creates the charges of a lease from its start. A lease taken over from Excel that started in 2019 would get every
month since 2019 charged. The payments for these months are not taken over: 5.1 only provides `zahlungen.csv` "für die
Übernahme der Vorauszahlungen 2026" (`docs/spec/05-schnittstellen-csv.md`, PDF p. 52). Every such tenant would show
large arrears. The spec doesn't say from which month on ImmoMaster creates charges.

## Decision
- `immomaster.ledger.charges-from` in `config/ledger.yml` is the first month with charges. Earlier months get none, for
  **all** leases, whether imported or entered by hand.
- The default is **2025-01**. The 2025 settlement needs the prepayment charges of 2025 (T-09, T-10, R-10).
- If 2025 is settled in Excel, set it to 2026-01 **before** leases are entered or imported.
- It is configuration, not a system parameter (F-84), because it is set once before go-live.

## Consequences
- Balances from before the cut-over are not taken over. Old arrears stay in the old solution.
- With the default, the payments of 2025 have to be recorded too. Otherwise 2025 shows as arrears and the 2025
  settlement counts no prepayments.
- Lowering the value later creates the charges of the added months in the next daily run. Raising it removes none.
- A settlement in ImmoMaster for a year before the cut-over would find no prepayments.
