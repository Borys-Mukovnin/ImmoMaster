# Deposit: limit basis and place in the lease wizard (F-14, BR-05, E-22, UC-04)

- Status: proposed (lease lead to confirm on #33)
- Date: 2026-12-03
- Issue: #33

## Context

BR-05 / E-22: for a residential lease the system warns when the deposit exceeds 3 net base rents
(Nettokaltmieten), and saves only with a reason. UC-04 lists "6. Kaution erfassen (optional)" before
"7. Speichern"; the binding wizard mockup (fig-09) has four steps and no deposit step. The spec
doesn't say which base rent counts when it changes over time.

## Decision

1. **Limit basis:** system parameter `lease.deposit-max-net-base-rents` (3) × the base rent of the
   **first condition period** (the rent agreed when the lease was concluded, § 551 Abs. 1 BGB).
   Later rent increases don't change the limit. Only the base rent counts; additional rent (garage)
   and prepayments don't. Garage/parking leases have no limit.
2. **Comparison:** the amount must be strictly greater than the limit to need a reason, so exactly
   3 base rents (T-22: 1,500 €) saves without a hint. At or below the limit a given reason is dropped.
3. **Place in the wizard:** the deposit is recorded after the lease is created. The confirmation
   page offers "Kaution erfassen (optional)" (UC-04 step 6); the detail page has "Kaution erfassen /
   bearbeiten". BR-05 is checked when the deposit is saved. Drafts and anonymized leases get no deposit.
4. **Privacy:** the reason may name the tenant, so anonymization (F-82) clears it together with the
   offset note, also in the audit history.

## Consequences

The wizard (mockup fig-09) stays unchanged. A deposit warning can't block creating the lease; it
appears when the deposit is saved. Should the lease lead prefer the current base rent as basis, only
`DepositServiceImpl.limitOf` changes.
