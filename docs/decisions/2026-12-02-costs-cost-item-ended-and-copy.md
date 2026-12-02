# Ending cost items and copying them from the previous year

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-02
- **Deciders:** Krischan (costs lead)
- **Spec refs:** F-31, BR-08, F-46

## Context
F-31 (`docs/spec/02.1.4-funktionen-costs.md`, PDF p. 15) says cost items "können jahresbezogen hinzugefügt
oder beendet und aus dem Vorjahr kopiert werden". The spec doesn't say what "beendet" means for an item
that already has invoices, or when an item counts as "already there" when copying into a year that
already has items. The first question was raised on #65; the costs lead decided both while implementing it.

## Decision
- **Ending = a flag on the item for its year** (`cost_item.ended`, default false). An ended item stays in
  its year and is settled there with its invoices as usual. Copying from the previous year skips it, so it
  doesn't appear in the next year. The end can be taken back while the year is not locked (BR-08).
- **Deleting** is only allowed for items without invoices. Items with invoices are ended instead.
- **Identity of an item within a property and year = cost type + name, ignoring case.** A year can't
  have two items with the same cost type and name (checked on create and update, and by the unique index
  `uq_cost_item_identity` on `(property_id, year, cost_type_id, lower(name))`). Two items of one cost
  type with different names (e.g. two maintenance contracts) are allowed.
- **Copy from the previous year** copies every non-ended item of year Y-1 into Y with all its fields
  (cost type, allocation key, name, cost group, contractor, reference, allocation factor) but without
  invoices. Items whose cost type and name already exist in Y are skipped, so the copy can be repeated.
- All writes, including ending and copying, check the settlement lock for the target year (the calendar
  year, R-01 default).

## Consequences
- New column `cost_item.ended` (costs migration); `CostService.costItems` still returns ended items,
  because they are settled in their year.
- Renaming an item in Y-1 after it was copied makes a later copy bring it over again under the new name.
  The clerk deletes the stale copy if needed.
