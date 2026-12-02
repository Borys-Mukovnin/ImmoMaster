# Ledger: correction months, negative charges, reference dates and open prepayments at release

- **Status:** accepted on 2026-12-02 by the ledger lead (Borys, repo owner), incl. rules 1, 3, 5 and 7 as revised in #129. The settlement lead (Krischan) was not available; his sign-off is **outstanding** and he reviews these rules later (see #129). Changes he asks for go into a new decision that supersedes this one.
- **Type:** spec
- **Date:** 2026-12-01, revised 2026-12-02 after the settlement review of #83
- **Deciders:** Borys (ledger lead); settlement lead (Krischan) for the F-43/F-25 parts
- **Spec refs:** R-10, R-11, R-12, R-14, E-02, E-03, E-23, F-22, F-25, F-43, F-46, BR-09, T-14

## Context
The public ledger API (#9) is the contract for settlement (F-25, F-43) and reporting (F-61, F-62). The
spec leaves five things open that change the numbers (`docs/spec/02.1.5-berechnungsregeln.md`, PDF p. 17–18,
and `docs/spec/01.4-fachliche-entscheidungen.md`):

1. R-10 counts prepayment charges "mit Fälligkeit in P". For CORRECTION charges
   ([2026-11-30-ledger-retroactive-corrections](2026-11-30-ledger-retroactive-corrections.md)) the due date
   isn't defined. A correction for November 2025 booked in February 2026 could fall into the wrong period.
2. Charges can be negative: negative corrections (BR-09) and settlement credit notes (F-25). R-14 sums "fällige
   Sollstellungen − verrechnete Zahlungen", but allocations are always positive and tied to a payment.
   Netting a credit note as a negative charge **and** applying it like a payment would count it twice.
3. A prepayment corrected downward after it was paid could give VZ_IST > VZ_SOLL, so settlement would credit
   the overpaid part while the ledger also keeps it as credit.
4. Reports at a past reference date (dashboard, arrears, T-21) must not count payments that arrived later.
5. **E-02 contradicts itself.** It credits only paid prepayments (IST) and says "offene Vorauszahlungen bleiben
   als Rückstand im Mietkonto". Its own rationale says "Rückstände werden nicht doppelt gefordert", and E-03 says
   "Der Anspruch auf Vorauszahlungen entfällt mit Abrechnungsreife". Example: cost share 1,000, VZ_SOLL 1,200,
   VZ_IST 900. R-11 gives a receivable of 100; keeping the 300 open prepayments as arrears as well charges the
   tenant 400 for costs of 1,000 of which 900 are paid.

## Decision
1. **Month and due date of corrections.** A CORRECTION charge carries the month it corrects (`charge.month`).
   Its due date is the later of that month's regular due date (3rd working day) and the booking date.
   Retroactive changes therefore never create arrears that are already overdue. A monthly charge and its
   corrections keep **their own due dates**; an arrears item is per (month, type, due date). Within a month and
   type a negative correction first reduces the charge with the latest due date; payments and credits settle
   the earliest due date first (E-03). **Period membership for R-10 and settlement uses `month`**, not the due
   date; for MONTHLY charges both are the same. A month belongs to a period if it overlaps the (inclusive)
   period, e.g. August for 15.08.–31.12. A SETTLEMENT_BALANCE charge gets the month of its due date; the differences of later releases of the
   same period (rule 6, rule 7) are booked in that same month with their own due date, so they net against
   it (rule 2) and never become a credit for other open items.
2. **Negative charges are credits, applied like payments.** Charges are first netted per (lease, month, type)
   over all origins. Whatever stays negative (a credit note, a net-negative correction) is applied to the oldest
   open charges in the allocation order of E-03, exactly like a credit from an overpayment (F-22). It is never
   also subtracted as a negative "due". Consequences: an arrears item always has an open amount > 0, and
   **`arrearsFor(lease, d).total()` equals `balancesFor(...).arrears`** for the same lease and date.
3. **VZ_SOLL and VZ_IST per month.** VZ_SOLL of a month and prepayment type is the net sum of its charges, but at
   least 0: a net-negative month is a credit under rule 2, not a negative prepayment. VZ_IST is what payments
   and credits settled on those charges, **capped at the month's VZ_SOLL**. Anything paid beyond that is credit
   in the ledger, not prepayment for the settlement. So 0 ≤ VZ_IST ≤ VZ_SOLL always holds.
   Credits count for VZ_IST (a credit note from last year's settlement that settled this year's prepayments was
   paid by the tenant). **Both VZ_SOLL and VZ_IST ignore the bookings of the same period's own settlement** (its
   credit note and the closing lines of rule 5). So they never depend on an earlier release of the period, and a
   re-release gets the same values as the first release. For that, once the period was released for the lease, VZ_SOLL,
   VZ_IST and the closing of rule 5 are computed **as at the day of the first release** (rule 4: charges due
   and payments dated on or before it). A payment made after the release never counts for the period, also
   not on a re-release.
4. **Reference date.** Every figure "at a reference date" counts only payments dated on or before that date and
   credits whose due date is on or before it. Charges due on the reference date are included. Whether they are
   already "in Verzug" (E-23, § 543 BGB) is reporting's decision.
5. **Open prepayments are closed at release (E-02, E-03).** When a settlement is booked (F-25), the ledger closes
   the open part of the lease's prepayment charges in the months of the settlement period, as negative lines of
   the same month and type (so rule 2 nets them and they never become a credit). They are no longer arrears. The settlement balance (R-11, on IST) already contains what was not paid.
   In the example: receivable 100, the 300 are closed, the tenant owes 100. This follows the IST rule of E-02,
   its rationale and E-03 (§ 366 BGB orientation); "offene Vorauszahlungen bleiben als Rückstand" applies until
   the period is settled. Payments that arrive after the release are applied to other open charges or kept as
   credit (E-03), not to the closed prepayments.
6. **Idempotency per release.** A settlement booking is keyed by (settlement period, lease, **release number**).
   UC-10 books at release (step 5), before letters exist (step 6), and all letters of one release carry the same
   number (F-46). The ledger books the difference to what is already booked for the period and lease and
   recomputes the closing of rule 5 the same way. The same number with the same balance is a no-op; the same
   number with a different balance or a lower number is rejected. Settlement keeps the release counter in its
   own table (`settlement_period.release_number`, #101).
   Every booked release is recorded (ledger table `settlement_booking`), also one that books no line, so a
   replay can never change it, and the period's own lines (rule 3) are found by the recorded period dates.
7. **Result 0 vs. reversal (F-46).** A booking with balance 0 means "settled with result 0": an earlier
   balance of the period is taken back, the closing of rule 5 stays. A lease that is **no longer part** of a
   re-released period is taken back with `reverseSettlementResult(lease, period, release)` instead: balance
   and closing are reversed with lines of the new release (due today), so the prepayments are open arrears
   again. Reversing a period that was never booked for the lease does nothing; the same release again is a
   no-op; a release that is already booked as a result is rejected. Added 2026-12-02 in #17 (ledger lead);
   settlement (#93) calls it for leases dropped from a re-release.

## Consequences
- ledger #11/#12/#14/#15/#17 implement exactly this; the `LedgerService` Javadoc states it.
- #17 needs an additive ledger migration: the data model's `UNIQUE (lease, month, type, origin)` would block two
  settlement bookings in one month, and the booking needs period, release number and the closing lines.
- settlement gets prepayments by month and never needs to know about corrections or credit notes. It sends the
  period's date range and release number (`settlement_period.release_number`, #101) with each booking.
- T-14 is tested end to end in #17 (receivable 100 in the ledger after release, open prepayments closed).
- reporting (#50, #52, #56) gets consistent numbers from `arrearsFor`, `balancesFor` and `incomeByMonth`.
- Side note: spec 2.3.4 and AGENTS.md rule 4 cite R-14 for rounding. R-12 is meant (R-14 is Rückstand).
