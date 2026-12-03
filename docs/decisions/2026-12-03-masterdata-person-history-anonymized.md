# Anonymizing and deleting persons also clears their change history

- **Status:** proposed
- **Type:** module
- **Date:** 2026-12-03
- **Deciders:** to be confirmed by the masterdata lead (Lukas) and the admin lead (Rawand)
- **Spec refs:** F-82, F-81, E-11, T-24, spec 3.7 (Löschkonzept)

## Context
E-11 (`docs/spec/01.4-fachliche-entscheidungen.md`, PDF p. 8–9) and the table in 3.7
(`docs/spec/03.6-performance-datenschutz-qualitaet.md`, PDF p. 37–38) require that the personal data of former tenants
is anonymized. F-81 requires a history of changes to personal data. The spec doesn't say what happens to the old values
in that history (`person_aud`), to the history of persons who were deleted because they never had a lease, or to the
person number.

The [retention decision](2026-12-01-admin-retention-purge-without-confirmation.md) already says that the history is kept
only as long as the data it belongs to, and that logins in it stay. Lease follows it for its deposit notes (#42).

## Decision
- **Anonymizing** a person overwrites the personal data in all revisions in `person_aud` with the same values as in
  `person`: last name "Anonymisiert", all other personal fields empty. Revisions, timestamps and logins stay, so it
  remains visible who changed the person and when, but not what.
- **Deleting** a person without a lease clears the history in the same way and at once. The deletion run finds its
  candidates through ended leases, so it would never reach these persons.
- **The person number** is replaced by `ANONYM-<id>`. The old number could lead back to the person, e.g. through import
  files. No other table refers to it. Nobody else can be given a number starting with `ANONYM-`.

## Consequences
- After anonymizing or deleting, the old values can't be restored, except from a backup. This also applies when a clerk
  deletes a person without a lease.
- The old person number is free again. Importing an old `personen.csv` once more would create the person anew, so old
  import files must be deleted after the migration.
- Not covered here: payer IBAN and remittance text of payments in `ledger` (see #182).
- A new personal field in `person` must be added to `Person.anonymize` and `PersonRepository.anonymizeHistory`. A test
  fails if it is forgotten, provided its sample person has a value in the new field.
