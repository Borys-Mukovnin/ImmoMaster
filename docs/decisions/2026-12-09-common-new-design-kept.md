# The new design stays; it differs from the UI mockups of the spec

- **Status:** accepted
- **Type:** spec
- **Date:** 2026-12-09
- **Deciders:** Rawand (team decision, see #320). Not a decision of the architecture owner: Borys did not answer on #320 and was not waited for.
- **Spec refs:** spec 3.5 (UI mockups, figure 7 and others)

## Context
PR #314 replaced the look of every page. The UI mockups in the spec are binding and show the old look (header with
brand, different navigation). #320 asked whether to keep the new design or go back.

## Decision
- The new design stays (option A in #320).
- Content, fields, routes and functions are as in the mockups. Only the look differs: layout, icons, colours.
- The deviation is to be noted in the acceptance protocol of 11.12.2026.

## Consequences
- The acceptance must be done against the new look. A reviewer comparing pixel by pixel with the mockups will see
  differences.
- The change was tested: `./mvnw verify` green, a hand check of phone, tablet and dark mode (#323), field borders at
  3:1 (#321).
- AGENTS.md rule 12 asks for the architecture owner for changes like this. That decision is still open: Borys can
  overrule this record on #320.
