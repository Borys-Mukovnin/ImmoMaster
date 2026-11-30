# English names in code, German UI

- **Status:** accepted
- **Type:** architecture
- **Date:** 2026-11-30
- **Deciders:** team
- **Spec refs:** 2.1.3 (package names), 3.5 (UI language German)

## Context
The spec is German and names the packages in German (`stammdaten`, `vertrag`, …). The team prefers English
identifiers. If nobody fixes the translations, four people and their agents will each pick a different
English word for the same thing (Mietvertrag → Lease/RentalContract/Tenancy …).

## Decision
- Code, DB schema, commits, PRs, issues and docs are **English**.
- [docs/glossary.md](../../glossary.md) is the **binding** German → English mapping, including package names
  (`stammdaten` → `masterdata`, `vertrag` → `lease`, `mietkonto` → `ledger`, `kosten` → `costs`,
  `abrechnung` → `settlement`, `bericht` → `reporting`, `dokument` → `document`). This satisfies "module
  structure per 2.1.3" one-to-one.
- Defined spec abbreviations stay unchanged (NHN, MSE, PNZ, AWE, AGT, WVZ, FEST, BetrKV).
- **UI text is German** (spec 3.5), written directly in templates/annotations.
- Requirement IDs (F-xx, R-xx …) are always quoted unchanged.

## Consequences
- New terms must be added to the glossary before wide use.
- For acceptance/presentation, the module mapping table in the glossary explains the names.
