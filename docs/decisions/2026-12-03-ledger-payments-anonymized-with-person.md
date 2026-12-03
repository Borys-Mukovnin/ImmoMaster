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
- The deletion run (admin, #44) calls `PaymentAnonymizationService.anonymizePayments(leaseId)` in the same transaction
  as the anonymization of lease and persons.

## Consequences
- After the run, the account statement in the application shows these payments without a remittance text. Whoever needs
  the full statement for 10 years has to archive it as a PDF or keep the bank's statement.
- Payments that were never assigned to a lease are not covered: the deletion run finds its candidates through leases.
  They have to be clarified first (UC-07 2a).
- A new personal field in `payment` must be added to `Payment.anonymize`, `Payment.hasPersonalData` and
  `PaymentRepository.anonymizeHistory`.
