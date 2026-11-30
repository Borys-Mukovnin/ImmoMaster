Closes #<issue>

**Requirement IDs:** F-xx, …
**Module:** <module>
<!-- Only if the "Architecture guard" check asks for it (foundational change). Add one real line, outside this comment:
Proposal: docs/architecture/decisions/<file>.md      (accepted on main)
Proposal: not-needed (<reason, e.g. patch version bump>)
New library? Say which module uses it and why (allowed without proposal if used only in that module).
-->


## What & why
<!-- 2–5 bullets. Link decisions in docs/decisions/ if any. -->

## How it was tested
<!-- Tests added (with @DisplayName IDs), manual checks, screenshots for UI. -->

## Checklist
- [ ] `./mvnw verify` green locally (format, tests, Modulith boundaries, coverage, migrations)
- [ ] Only my module touched. Hotspot changes are in a separate `shared:` PR
- [ ] Every implemented ID has a test asserting the spec behaviour
- [ ] Money as `Money`/`BigDecimal`; migrations via `scripts/new-migration.sh`, no edits to merged ones
- [ ] Names from `docs/glossary.md`; UI text German; Javadoc on public service methods
- [ ] Permissions enforced server-side (role table in modules.md)
- [ ] Self-review done (`spec-checker` + `pr-reviewer` or the same checklist manually)

## Notes for the reviewer
<!-- Open questions, follow-ups, things you are unsure about. -->
