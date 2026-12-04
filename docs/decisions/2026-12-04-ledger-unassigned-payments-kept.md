# Payments never assigned to a lease are not anonymized in R1

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-04
- **Deciders:** Borys (ledger lead), see #201
- **Spec refs:** F-82, F-21, E-11, UC-07 2a, spec 3.7 (Löschkonzept)

## Context
The deletion run finds former tenants through their leases. A payment that is never assigned to a lease is not reached
and keeps payer IBAN and remittance text. The table in 3.7 (`docs/spec/03.6-performance-datenschutz-qualitaet.md`,
PDF p. 37–38) has no retention period for such payments.

## Decision
R1 does **not** anonymize unassigned payments. They are open work (UC-07 2a): the clerk needs IBAN and remittance text to
assign them, and the dashboard shows an alert for them.

## Consequences
- No code change. Once such a payment is assigned to a lease, the
  [rules for assigned payments](2026-12-03-ledger-payments-anonymized-with-person.md) apply, also if that lease is
  already anonymized.
- Known gap: the payer data of a payment that nobody ever clarifies has no deletion date. A period for it would need a
  new decision after R1.
