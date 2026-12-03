# Settlement year of invoices and negative invoice amounts

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-03
- **Deciders:** Krischan (costs lead)
- **Spec refs:** F-32, E-09, BR-09, BR-08

## Context
E-09 (`docs/spec/01.4-fachliche-entscheidungen.md`) says invoices are assigned by service period:
the settlement year is proposed from the end of the service period and can be overridden. In our
model an invoice belongs to a cost item, and a cost item belongs to one property and year (F-31). The
`invoice` table has no settlement-year column. The spec doesn't say what happens when an invoice's
settlement year differs from the year of the cost item the clerk enters it for.

The baseline schema allows negative invoice amounts ("credit notes"). BR-09 says amounts are ≥ 0
except correction bookings, and issue #70 asks to reject negative invoice amounts.

## Decision
- **The settlement year of an invoice is the year of its cost item.** No new column.
- `InvoiceData.settlementYear` is optional. Without it the year of the service period's last day is
  used (E-09 proposal, `InvoiceService.proposedSettlementYear`). With it, that year is used.
- If that year differs from the year of the cost item the clerk chose, the invoice is stored at the
  item with the **same cost type and name** (the F-31 identity, see
  [2026-12-02-costs-cost-item-ended-and-copy.md](2026-12-02-costs-cost-item-ended-and-copy.md)) in
  that year of the same property. If there is no such item, the write is rejected with a German
  message asking the clerk to create it first or to change the settlement year. Items are not created
  automatically.
- Changing an invoice's settlement year moves it to the matching item of the new year. On update, a
  missing settlement year keeps the stored year (no silent re-proposal). Both years
  must be unlocked (BR-08), and an event is published for both years.
- **Invoice amounts must be ≥ 0** (BR-09), checked by `InvoiceService`. Credit notes are entered as
  a lower invoice amount. The entity still accepts negative amounts so a later correction booking
  (not in R1) doesn't need a schema change.

## Consequences
- The UI (separate issue) shows `proposedSettlementYear` next to the service period and lets the
  clerk override it. After saving, it shows where the invoice went (`InvoiceDetails.costItemId`,
  `settlementYear`).
- A late invoice for last year (e.g. dated 12.01.2026 for winter service 2025) needs the 2025 item
  to exist. That is normally true, because the year was being settled.
