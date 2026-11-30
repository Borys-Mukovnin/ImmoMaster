# Decisions (spec interpretations & module-level)

Lightweight decisions that every agent and human must respect:

- **spec**: how we interpret an unclear, contradictory or incomplete part of the Pflichtenheft.
- **module**: a design choice inside one module that others should know about (e.g. how an API behaves).

**Architecture-level changes are not decided here.** Frameworks, module structure, cross-cutting
patterns, build/CI and team rules go through an **Architecture Change Proposal** that the architecture
owner explicitly approves: [docs/architecture/decisions/](../architecture/decisions/README.md).

## Rules

- **One file per decision**, named `YYYY-MM-DD-short-slug.md`. Use a date, not a number, so parallel
  branches never collide.
- Add it in the PR that needs it. Approval: the lead of the affected module (if several modules are affected,
  all their leads).
- Never rewrite an accepted decision. Add a new one that supersedes it and set the old one's status to
  `superseded by <file>`.
- Agents: before implementing, `grep -ril "<topic or ID>" docs/decisions/ docs/architecture/decisions/`.

## Template

```markdown
# <Title>

- **Status:** proposed | accepted | superseded by <file>
- **Type:** spec | module
- **Date:** YYYY-MM-DD
- **Deciders:** <names>
- **Spec refs:** F-xx, E-xx, R-xx … (if any)

## Context
What is unclear / what problem do we have? Quote the spec location (file + PDF page).

## Decision
What we do. Be concrete enough that an agent can implement it without asking.

## Consequences
What follows, for which modules; what we give up.
```
