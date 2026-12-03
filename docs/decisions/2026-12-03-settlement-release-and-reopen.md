# Settlement: release, control totals, reopen and due date of the booking

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Krischan (settlement lead)
- **Spec refs:** F-46, F-25, R-13, BR-08, UC-10 (steps 4b, 5, 5a), 2.3.3, T-14, T-28

## Context
The release workflow (#93) needs four rules the spec does not fix (`docs/spec/02.2-use-cases.md` UC-10,
`docs/spec/02.1.5-berechnungsregeln.md` R-13, `docs/spec/02.1.4-funktionen-settlement.md` F-46, PDF p. 15–19):

1. UC-10 4b says a violated control total blocks the release and the check report shows the item. So a
   period can be CALCULATED with violated control totals. The stored results (party settlements, lines)
   don't contain the vacancy shares, so the release can't recompute R-13 from them.
2. 2.3.3 only lists FREIGEGEBEN → OFFEN for reopening. UC-10 5a ("Nach Freigabe festgestellter Fehler")
   usually happens after the letters went out, i.e. in ABGESCHLOSSEN.
3. F-25 books the result into the ledger, but no due date for the receivable or credit note is given.
4. Whether `released_at`/`released_by` are cleared on reopen.

## Decision
1. **Control totals are stored with the calculation.** `settlement_period.control_totals_passed` is set by
   the calculation (engine run, #92) via `SettlementPeriod.recordControlTotals`. A release requires
   CALCULATED **and** `control_totals_passed = true`; otherwise it is rejected with a German message.
   Every reset to OPEN (input change, reopen) clears the flag.
2. **Reopen from RELEASED and CLOSED.** An administrator can reopen both, with a required reason (max. 500
   characters). The period goes back to OPEN and its results are discarded like on an input change, so it
   must be recalculated. The audit log records the reason and the previous status (`SETTLEMENT_REOPENED`).
   The ledger bookings stay until the next release; that release gets the next release number, books only
   the difference (ledger idempotency, decision 2026-12-01 rule 6/7), reverses the booking of leases that
   are no longer settled, and its letters get the new version.
3. **Due date = release day (Europe/Berlin) + 30 days** (`SettlementReleaseService.PAYMENT_TERM_DAYS`), the
   tenant's usual time to check the settlement after receiving it.
4. **`released_at`/`released_by` are kept on reopen** and overwritten by the next release. The history is
   in Envers and the audit log.

## Consequences
- settlement: new migration (own table), `SettlementReleaseService` (public), `SettlementLock` bean.
- #92 (engine run) must call `recordControlTotals` after setting CALCULATED; until then only tests set it.
- costs, lease and ledger get a real `SettlementLock` bean; their `ObjectProvider` fallbacks no longer
  apply (follow-up: switch them to plain constructor injection).
- Reopening a CLOSED period means letters already sent get a corrected version 2; that is intended (5a).
