# The admin module may use the ledger module's public API

- **Status:** accepted
- **Type:** module-structure
- **Date:** 2026-12-03
- **Proposed by:** Borys via Claude Code
- **Approved by:** Borys, 2026-12-04
- **Affected modules:** admin, ledger
- **Spec refs:** F-82, F-83, E-11, E-20, S-04, T-24, 3.7, 5.1
- **Triggered by:** #43, #145 (and the review of #182)

## Problem
Two R1 requirements of admin need data or functions of ledger, but `admin` may only use `common`, `masterdata`, `lease`
and `settlement` (overview.md §2, `admin/package-info.java`):

- **Deletion run (F-82, #43):** the table in spec 3.7 anonymizes a former tenant only if the account is balanced
  ("Konto ausgeglichen"). Only ledger knows that. The issue already names `LedgerService.arrearsFor`, which
  `ModularityTests` would reject.
- **CSV import (F-83, #145):** `zahlungen.csv` (spec 5.1) takes over the prepayments of 2026. Payments belong to ledger.
  The issue leaves this file out until there is an accepted proposal, so F-83 would stay incomplete.

## Proposal
Add `ledger` to the allowed dependencies of `admin`:

- `src/main/java/de/immomaster/admin/package-info.java`:
  `allowedDependencies = {"common", "masterdata", "lease", "ledger", "settlement"}`
- `docs/architecture/overview.md` §2, the row of `admin`, and the module card of admin in `docs/architecture/modules.md`

Nothing else changes. admin uses only ledger's public package, as every module does.

## Why this is better
- admin is in layer 4 and ledger in layer 2, so the call points downward as rule 1 of
  [cross-module communication](2026-11-30-cross-module-communication.md) wants it. ledger doesn't depend on admin, so
  there is no cycle.
- settlement and reporting already use ledger the same way.
- The deletion run can check the balance again in its own transaction right before anonymizing.

## Alternatives considered
| Option | Pros | Cons | Why not |
|---|---|---|---|
| Keep current approach | No change | "Konto ausgeglichen" can't be checked, so data could be anonymized while the tenant still owes money; `zahlungen.csv` can't be imported | Two R1 requirements stay incomplete |
| Port in `common`, implemented by ledger | No new dependency | Ports are meant for questions from lower to higher modules; here the higher module asks. More code for the same coupling | Works around the rule instead of using it |
| Ask through settlement, which may use ledger | No new dependency | settlement would get methods that have nothing to do with settlements | Wrong owner |
| Import payments with an SQL script | No code | No validation, allocation or audit entry; spec 5.1 wants a CSV file with a dry run | Only as a fallback if time runs out |

## Impact & cost
- Effort: about 15 minutes for the table, `package-info.java` and the module card. No existing code changes.
- Effect on the deadline: positive, it unblocks parts of #43 and #145.
- Risks: low. admin gets one more module it can break on; `ModularityTests` still checks the rest.
- Does it contradict the Pflichtenheft? No. 2.1.3 doesn't forbid it, and 3.7 and 5.1 need it.
- Rollback plan: remove the entry again; `ModularityTests` then shows every place that uses it.

## Implementation plan (if accepted)
1. `shared:` PR: the entry in `package-info.java`, `overview.md` and `modules.md`.
2. #43 uses `LedgerService.arrearsFor` for the balance check.
3. New issue: import `zahlungen.csv` through a ledger import API (after #145).

## Decision notes
Accepted. The deletion run can't check "Konto ausgeglichen" (3.7, UC-15) without ledger, and the call points downward.

Condition for #43: `arrearsFor` only finds what the tenant owes, not a credit they still have.

- Arrears **block** the anonymization.
- A remaining credit (`LeaseBalance.balance()` > 0) does **not** block it, but the proposal list shows the amount, so that
  the administrator can check the refund before confirming. It can't block: ledger can't book refunds (payments must be
  positive), so a former tenant whose last settlement ended in a credit would never be anonymized.

#202 was merged before this decision, with the status still "proposed". This change records the decision.
