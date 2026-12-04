# Allowed values of the system parameters and placeholders of the letter texts

- **Status:** proposed
- **Type:** module
- **Date:** 2026-12-04
- **Deciders:** to be confirmed by the admin leads (Rawand, Lukas)
- **Spec refs:** F-84, E-03, E-21, E-22, E-23, R-09, 3.7

## Context
F-84 (`docs/spec/02.1.4-funktionen-admin.md`, PDF p. 17) makes the parameters editable, but the spec only gives
default values, no limits. #142 asks for sensible ranges, so that a typo can't break a reading module or
trigger a deletion by accident.

## Decision
The defaults of the spec don't change. The administrator may set:

| Parameter | Default | Allowed |
|---|---|---|
| `ledger.allocation-order` | prepayments, additional rent, base rent | the five rent components, each exactly once |
| `costs.co2-tiers` | R-09 table | 1–20 tiers, lower bounds start at 0 and ascend, share 0–100 %, 2 decimals |
| `reporting.arrears-notice-days` | 5 | 0–60, whole |
| `reporting.arrears-warning-monthly-rents` | 1 | 0.1–12, 2 decimals |
| `settlement.deadline-months` | 12 | 1–24, whole |
| `settlement.deadline-warning-months` | 3 | 0–12, whole |
| `lease.deposit-max-net-base-rents` | 3 | 1–12, whole |
| `admin.retention.person-months` | 24 | 1–120, whole |
| `admin.retention.documents-years` | 10 | 1–30, whole |
| `admin.retention.audit-log-months`, `admin.retention.user-months` | 12 | 6–120, whole (purged without confirmation, so `1` instead of `12` must not pass) |
| `document.rent-cap-percent` | 20 | 0–100, 2 decimals |

- The ranges only catch typos. They don't check whether a value is lawful (e.g. § 556 BGB, § 147 AO); that stays
  the administrator's responsibility.
- **Allocation order and CO2 tiers are settlement input.** They can't be changed while any settlement period is
  CALCULATED. Otherwise the release would book stored results that don't match the new value (spec 2.3.3: every
  data change resets a calculated period to OPEN). Admin refuses the change instead of resetting the period,
  because settlement has no event or API for it yet.
- A parameter without a rule in `ParameterRules` is shown but can't be changed. A migration that seeds a
  parameter adds its rule; a test fails otherwise.
- **Text blocks:** the allowed placeholders are those named in the block's `description`, which only migrations
  write. A module that offers a new placeholder updates the description with a migration of admin.

## Consequences
- A new limit is a one-line change in `ParameterRules`.
- Retention periods can be shortened within the range; the next purge or deletion run then works with the new
  value. Every change is in the audit log with the old and new value.
- RELEASED periods don't block a change. Settlement stores the CO2 split with the calculation, so letters created
  after a change of the tiers still show the split of the result (#248). Periods calculated before #248 have no
  stored split and still read it live: create their letters before changing the tiers, or reopen and recalculate.
