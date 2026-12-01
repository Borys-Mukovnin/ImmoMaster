---
name: create-issues
description: Turn spec requirements (F-IDs, a module, or "bootstrap") into well-formed, appropriately sized GitHub issues with labels, acceptance criteria and dependencies. Use when planning work or filling the backlog.
argument-hint: <F-IDs | module name | bootstrap>
---

# Create issues for: $ARGUMENTS

1. Resolve the scope:
   - `bootstrap` → tasks B-1 … B-6 from `docs/process/bootstrap.md` (labels `module:infra`/`module:common`).
   - module name → all **R1** F-IDs of that module from `docs/architecture/modules.md`.
   - F-IDs → those requirements.
2. Avoid duplicates: `gh issue list --state all --search "<ID> in:title,body" --json number,title`.
3. Read the spec text for each ID (via `docs/spec/00-INDEX.md`; diagrams and UI mockups as PNGs in `docs/spec/figures/`) plus related E-/R-/BR-/T-IDs.
4. Size: one issue ≈ one PR ≈ ≤ 1 day. Split large requirements (e.g. "service + tests" and "UI"),
   combine trivial ones of the same module.
5. Each issue (use the structure of `.github/ISSUE_TEMPLATE/task.yml`):
   - Title: `[<module>] <imperative summary> (<IDs>)`
   - Body: Requirement IDs · Spec refs (chapter file + PDF page) · Goal · **Acceptance criteria** (testable,
     incl. the spec's edge cases and related BR/E/R rules and acceptance tests T-xx) · Touches (module, new
     API?, migrations?) · `Blocked by #N` · Out of scope.
   - Labels: `type:feature`, `module:<m>`, `release:R1`, `status:ready` (or `status:blocked` if blockers).
6. Show the user the list (titles + dependencies) **before** creating. Then
   `gh issue create --title … --body-file … --label …`. Create blockers first so you can reference numbers.
7. Print a summary table: number, title, labels, blocked by.
