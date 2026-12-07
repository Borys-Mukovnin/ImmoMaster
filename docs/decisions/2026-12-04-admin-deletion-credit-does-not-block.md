# A remaining credit does not block the deletion of a former tenant

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-04
- **Deciders:** Rawand (admin lead: deletion), see #273; Borys (ledger lead) set the rule when approving
  [admin may use ledger](../architecture/decisions/2026-12-03-admin-may-use-ledger.md) on 2026-12-04.
- **Spec refs:** F-82, E-11, T-24, spec 3.7 (Löschkonzept)

## Context
E-11 and the table in 3.7 (`docs/spec/03.6-performance-datenschutz-qualitaet.md`, PDF p. 37) make the personal data of a former tenant due "24 Monate nach dem späteren
Zeitpunkt von Vertragsende und Freigabe der letzten Abrechnung; **Konto ausgeglichen**". The last part
has two readings: the account must show exactly 0.00 €, or the tenant must not owe anything. A credit
(Guthaben) is a balance in the tenant's favour, not a debt.

The ledger cannot book the payout of a credit in R1: there is no charge type and no service for a
refund. A strict 0.00 € rule would therefore keep a tenant with a credit from being anonymized, even
after the money was paid back, which contradicts the 24-month retention and Art. 17 GDPR.

The implementation (`DueTenants.dueSince`) checks `LedgerService.arrearsFor(leaseId, today).isEmpty()`.
`arrearsFor` reports open **debits** only, so a credit does not block. The proposal list shows the
credit per lease with the link to the account statement and the hint "Bitte Auszahlung prüfen"
(`templates/admin/deletions.html`). The rule was so far only recorded in the decision notes of the
architecture proposal named above; this file records it as a spec interpretation.

## Decision
1. A remaining **debit** (Rückstand) blocks the anonymization until it is paid or corrected.
2. A remaining **credit** (Guthaben) does **not** block it. The proposal list shows the amount and asks
   the administrator to check the refund before confirming; the confirmation dialog repeats that the
   account statements have to be exported first.
3. The check is `LedgerService.arrearsFor(leaseId, today)` (debits only). It stays the single source of
   truth; admin does not read ledger tables.
4. The credit stays on the lease and in the ledger after the anonymization, like all financial data;
   the payments lose their personal fields with the person
   ([payments anonymized with person](2026-12-03-ledger-payments-anonymized-with-person.md)).

## Consequences
- Former tenants with a credit become due after the retention period even though nothing was paid out.
  The administrator is responsible for the payout before confirming. An account statement that is
  still needed must be exported before the run is confirmed; ImmoMaster archives no PDF of it
  ([account statements](2026-12-04-ledger-account-statements-not-archived.md)).
- If the ledger gains refund booking in R2, this decision is revisited: a refund could clear the credit
  before the anonymization, and the rule can then require 0.00 €.
- A new source of open debits must keep `arrearsFor` complete, or the deletion run would anonymize
  someone who still owes money.
