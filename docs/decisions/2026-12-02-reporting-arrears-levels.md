# Arrears levels: when a charge is overdue and how the three levels are tested

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-02
- **Deciders:** Borys (reporting lead)
- **Spec refs:** F-61, E-23, R-14, T-21

## Context
E-23 (`docs/spec/01.4-fachliche-entscheidungen.md`, PDF p. 8–9) defines three arrears levels: Hinweis
("Rückstand > 0 nach Fälligkeit + 5 Tage"), Warnung ("≥ 1 Monatsmiete"), kritisch ("Kündigungsgrund nach
§ 543 Abs. 2 Nr. 3 BGB erreicht"). R-14 sets the monthly rent for the levels to the current gross rent
(Warmmiete). T-21 expects "Warnung" after the November due date and "kritisch" after the December due
date for 650 € gross rent. The ledger returns everything due **on or before** the reference date and
leaves it to reporting whether an item due exactly on the reference date is already overdue (`Arrears`
Javadoc). The spec says nothing about that day, about which charges count for the legal test, or about
which rent applies after the lease has ended.

## Decision
1. **Overdue ("in Verzug") from the day after the due date.** Rent is due on a calendar date, so the
   tenant is in default without a reminder from the next day (§ 286 Abs. 2 Nr. 1 BGB). Only open items
   with due date **before** the reference date count; an item due on the reference date is ignored.
2. **Entry only after the grace period.** A lease is listed only if it has overdue items and the
   reference date is after the oldest overdue due date + `reporting.arrears-notice-days` (5). The
   amount is the sum of all overdue items, settlement back payments included (R-14).
3. **Monthly rent** = sum of the lease's rent components valid on the reference date, or on the last
   day of the lease if it ended earlier (from `LeaseService.rentComponentsFor`). Without rent
   components (amount 0), only the Hinweis level applies.
4. **Warnung:** amount ≥ `reporting.arrears-warning-monthly-rents` (1) × monthly rent.
5. **kritisch** (§ 543 Abs. 2 Nr. 3 BGB with § 569 Abs. 3 Nr. 1 BGB). Only rent items count
   (`ChargeType.isRent()`; a settlement back payment is not rent), grouped by the month they belong to
   (one month = one due date of the rent):
   - (a) two consecutive months both have open rent, and their sum is **more than** one monthly rent; or
   - (b) rent is open in at least two months (so the arrears span more than two due dates), and the open rent of all months together is **at least** two monthly rents.

   The same rule applies to garage/parking leases. § 569 Abs. 3 Nr. 1 only covers housing, but the
   "nicht unerheblicher Teil" of § 543 is read the same way in practice, and a stricter rule there
   would only be a different alert.
6. The highest matching level wins.

## Consequences
- T-21: Warnung from the 6th day after the November due date; kritisch from the day after the
  December due date.
- The legal rule is fixed logic in `reporting.internal.ArrearsLevels`; only the two E-23 thresholds
  are system parameters.
- The alert source reports WARNING and CRITICAL only, so small amounts stay in the arrears list.
