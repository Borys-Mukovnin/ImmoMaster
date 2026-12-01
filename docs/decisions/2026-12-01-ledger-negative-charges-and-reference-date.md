# Ledger: correction months, negative charges and reference dates

- **Status:** proposed
- **Type:** spec
- **Date:** 2026-12-01
- **Deciders:** Borys (ledger lead); settlement lead (Krischan) for the F-43/F-25 parts
- **Spec refs:** R-10, R-11, R-12, R-14, E-02, E-03, E-23, F-22, F-25, F-43, BR-09

## Context
The public ledger API (#9) is the contract for settlement (F-25, F-43) and reporting (F-61, F-62). The
spec leaves four things open that change the numbers (`docs/spec/02.1.5-berechnungsregeln.md`, PDF p. 17–18):

1. R-10 counts prepayment charges "mit Fälligkeit in P". For CORRECTION charges
   ([2026-11-30-ledger-retroactive-corrections](2026-11-30-ledger-retroactive-corrections.md)) the due date
   isn't defined. A correction for November 2025 booked in February 2026 could fall into the wrong period.
2. Charges can be negative: negative corrections (BR-09) and settlement credit notes (F-25). R-14 sums "fällige
   Sollstellungen − verrechnete Zahlungen", but allocations are always positive and tied to a payment.
   Netting a credit note as a negative charge **and** applying it like a payment would count it twice.
3. A prepayment corrected downward after it was paid could give VZ_IST > VZ_SOLL, so settlement would credit
   the overpaid part while the ledger also keeps it as credit.
4. Reports at a past reference date (dashboard, arrears, T-21) must not count payments that arrived later.

## Decision
1. **Month and due date of corrections.** A CORRECTION charge carries the month it corrects (`charge.month`).
   Its due date is the later of that month's regular due date (3rd working day) and the booking date.
   Retroactive changes therefore never create arrears that are already overdue. **Period membership for R-10
   and settlement uses `month`**, not the due date; for MONTHLY charges both are the same. A SETTLEMENT_BALANCE
   charge gets the month of its due date.
2. **Negative charges are credits, applied like payments.** Charges are first netted per (lease, month, type)
   over all origins. Whatever stays negative (a credit note, a net-negative correction) is applied to the oldest
   open charges in the allocation order of E-03, exactly like a credit from an overpayment (F-22). It is never
   also subtracted as a negative "due". Consequences: an arrears item (per month and type) always has an open
   amount > 0, and **`arrearsFor(lease, d).total()` equals `balancesFor(...).arrears`** for the same lease and date.
3. **VZ_IST is capped at the net VZ_SOLL** per month and prepayment type. Anything paid beyond that is credit
   in the ledger, not prepayment for the settlement. So VZ_IST ≤ VZ_SOLL always holds.
4. **Reference date.** Every figure "at a reference date" counts only payments dated on or before that date and
   credits whose due date is on or before it. Charges due on the reference date are included. Whether they are
   already "in Verzug" (E-23, § 543 BGB) is reporting's decision.

## Consequences
- ledger #11/#12/#14/#15/#17 implement exactly this; the `LedgerService` Javadoc states it.
- settlement gets prepayments by month and never needs to know about corrections or credit notes.
- reporting (#50, #52, #56) gets consistent numbers from `arrearsFor`, `balancesFor` and `incomeByMonth`.
- Side note: spec 2.3.4 and AGENTS.md rule 4 cite R-14 for rounding. R-12 is meant (R-14 is Rückstand).
