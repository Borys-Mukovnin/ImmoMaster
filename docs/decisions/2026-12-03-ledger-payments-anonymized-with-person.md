# Payments lose payer IBAN and remittance text together with the person

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Borys (ledger lead; delegated to the recommendation of their Claude Code session, see #182)
- **Spec refs:** F-82, F-81, E-11, T-24, spec 3.7 (Löschkonzept)

## Context
Payments hold the payer's IBAN and the remittance text, which often contains the tenant's name. The table in 3.7
(`docs/spec/03.6-performance-datenschutz-qualitaet.md`, PDF p. 37–38) has two rows that could apply:

- "Personendaten ehemaliger Mieter (inkl. Bankdaten, Kontakt)": anonymize 24 months after the lease end or the release
  of the last settlement, whichever is later.
- "Abrechnungsschreiben, Kontoauszüge, Belege (PDF)": keep for 10 years in a locked archive.

## Decision
- Payer IBAN and remittance text are anonymized **together with the person**. The first row names bank data
  explicitly; the second is about archived PDF documents, not about the operative tables.
- The fields are emptied in `payment` and in all revisions in `payment_aud`, as masterdata and lease do it
  ([person history](2026-12-03-masterdata-person-history-anonymized.md)).
- Amount, date, designation, lease and allocations stay, so balances and settlements don't change.
- The deletion run (admin, #44) doesn't call ledger, which the module rules forbid. lease publishes
  `LeaseAnonymizedEvent`, and ledger anonymizes the payments right after the commit. A daily run in ledger makes up for
  failed events and covers payments that are assigned to an already anonymized lease.

## Consequences
- Payments are not part of the deletion run's transaction. If their anonymization fails, it happens a day later at most.
- The account statement in the application then shows these payments without remittance text and IBAN. A statement
  that must be kept for 10 years has to be archived **before** the run is confirmed. ImmoMaster doesn't do that yet
  (#200).
- Payments that were never assigned to a lease are not covered (#201).
- A new personal field in `payment` must be added to `Payment.anonymize`, `Payment.hasPersonalData`,
  `PaymentRepository.leasesWithPersonalData` and `PaymentRepository.anonymizeHistory`.
