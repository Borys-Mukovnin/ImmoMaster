# Retention purge of audit log and user accounts runs without confirmation; logins in history are kept

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-01
- **Deciders:** Rawand (admin lead: security, users, audit, deletion)
- **Spec refs:** F-82, F-81, E-11, spec 3.7 (Löschkonzept)

## Context
F-82 (`docs/spec/02.1.4-funktionen-admin.md`, PDF p. 17) describes the deletion concept as "monatliche
Ermittlung fälliger Datensätze, Vorschlagsliste, Bestätigung durch den Administrator, Anonymisierung,
Protokoll". The table in 3.7 (`docs/spec/03.6-performance-datenschutz-qualitaet.md`, PDF p. 37–38)
lists per data category only the measure: former tenants are anonymized, documents are archived and then
deleted, while the audit log (12 months) and user accounts (12 months after deactivation) are simply
deleted ("Löschung"). It does not say whether these two categories also need the proposal list and
confirmation.

Deleting a user account also leaves its login in the history: `revinfo.username` (F-81) and the
`created_by` / `modified_by` columns of every module's tables. These are plain text without foreign key.

## Decision
1. **Proposal list and admin confirmation apply only to personal data of former tenants** (anonymization,
   T-24) and, later, to documents after their retention period. The audit log and deactivated user
   accounts are deleted **automatically** by the monthly retention purge (#38), without confirmation.
   Each run is recorded in the audit log with counts only.
2. **Logins in the history are kept** after the account is deleted: `revinfo.username` and
   `created_by` / `modified_by` stay unchanged. A login is a pseudonymous internal identifier of an
   employee, not tenant data, and it is needed to keep the change history (F-81) traceable.
   Retention of that history follows the retention of the data it belongs to.

## Consequences
- No module has to change its audit columns when a user account is deleted.
- Admins do not have to confirm routine deletions of logs and accounts. The proposal list stays reserved
  for the decisions with legal weight (tenant data, documents).
- If the customer later requires removing employee logins from the history, a new decision supersedes
  this one and the affected modules replace the login with a placeholder.
