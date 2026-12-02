# Alerts without a property: unassigned payments and deletion runs

- **Status:** accepted
- **Type:** module
- **Date:** 2026-12-02
- **Deciders:** Borys (reporting lead)
- **Spec refs:** F-64, F-21, F-82, 3.6, 3.7

## Context
The dashboard (F-60, figure 7, `docs/spec/03.5-benutzerfuehrung.md`, PDF p. 34) shows alerts for one
property or for all. Unassigned payments (F-21) and deletion runs (F-82, 3.7) belong to no property.
Issue #55 asks where they appear. Figure 7 shows the dashboard of one property
("Fachinformatikerstraße 31") with the banner "1 Zahlung ohne Zuordnung".

## Decision
1. **Every view.** Both alerts appear on the dashboard of every property and of all properties, like in
   figure 7. A payment without a lease could belong to any property, and the team should notice it
   wherever it looks. They carry no property (`Alert.propertyId() == null`), so within their level they
   come after the property alerts.
2. **Unassigned payments:** one WARNING for all payments with no lease, dated on or before the reference
   date. With one payment it shows date, amount and the remittance info (shortened to 60 characters,
   as in figure 7). With several it shows count, total and the oldest date. The IBAN is never shown
   (3.6 data minimisation), and IBAN-like text in the remittance info is replaced by "[IBAN]". All
   roles see the remittance info: MANAGEMENT may read payments anyway (role table 3.3.1). Link: the
   clarification list `/ledger/payments/open` (#16).
3. **Deletion runs:** one INFO per run with status `PROPOSED`, detected on or before the reference date
   (German time) and with at least one record, "Löschvorschlag vom TT.MM.JJJJ mit n Datensätzen wartet
   auf Bestätigung". **ADMIN only**, because only the administrator can confirm (role table, 3.3.1).
   Link: `/admin/deletions` (#44).
4. **Current state, past dates.** Both alerts use the current state (`lease_id IS NULL`,
   `status = 'PROPOSED'`); the reference date only limits payment and detection dates. A dashboard for
   a past date therefore does not show payments assigned or runs confirmed since then: these are
   *open* alerts, not history.

## Consequences
- The links lead to pages that #16 and #44 build. Until then they end in "not found".
- The role check uses the logged-in user (Spring Security), so `AlertService` stays the same for all
  callers. Without a logged-in user (e.g. a background job) no deletion alert is produced.
