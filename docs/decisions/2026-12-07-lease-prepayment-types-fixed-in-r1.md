# Release 1 keeps the three fixed prepayment types; a catalog follows in Release 2

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-07
- **Deciders:** Rawand (lease lead) recommends it, see #271. Open: Borys (ledger lead), Krischan (settlement lead) and the
  customer (Auftraggeber), because Release 1 delivers less than the spec asks (4.6.6).
- **Spec refs:** F-11, NF-14, E-02, R-10, 4.6.6

## Context
F-11 (`docs/spec/02.1.4-funktionen-lease.md`, PDF p. 14) lists the prepayments "je Art: Betriebskosten, Heizkosten,
Hausstrom/Wasser; Arten pflegbar". NF-14 (`docs/spec/03.1-umgebung-rollen-datenvolumen.md`, PDF p. 30) asks for new
"Vorauszahlungsarten" without a program change.

The code has exactly these three types, fixed in `lease.RentComponentType`, the check constraint
`ck_rent_component_type`, `ledger.ChargeType`, the condition forms and the settlement input. A catalog would change
lease, ledger and settlement and the database after the feature freeze of 04.12.2026, close to the settlement results
that must match the 2025 reference values.

## Decision
- Release 1 has the three prepayment types Betriebskosten, Heizkosten and Hausstrom/Wasser. They are not maintainable.
- The maintainable catalog ("Arten pflegbar", and the prepayment part of NF-14) moves to Release 2.

## Consequences
- A fourth prepayment type needs a program change and a migration in Release 1.
- F-11 and NF-14 are only partly met at acceptance. This needs the customer's consent through a change request, and the
  Pflichtenheft has to be updated (4.6.6). Until then this file stays "proposed".
- The other parts of NF-14 (cost types, allocation keys, text blocks) are not covered by this decision.
- The Release 2 catalog changes three modules, so it may need an architecture change proposal.
