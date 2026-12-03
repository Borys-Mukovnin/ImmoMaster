---
name: implement-issue
description: Implement one GitHub issue end to end following the team workflow (claim, worktree branch, spec lookup, implement inside the module, tests, verify, draft PR, self-review, merge). Use when asked to work on / implement / pick up an issue number.
argument-hint: <issue-number>
---

# Implement issue #$ARGUMENTS

Follow `docs/process/workflow.md` exactly. Rules: `AGENTS.md`. Collisions: `docs/process/coordination.md`.

## 1. Understand & claim
1. `gh issue view $ARGUMENTS --json number,title,body,labels,assignees,state,comments`
2. Stop if: it is closed, not `status:ready` (exception: your own claim or a handoff to you), or has open blockers
   ("Blocked by #N": check each with `gh issue view N --json state`). Tell the user and suggest the next
   available issue (workflow.md, "Which issue next?"). Another module lead or an assignee on a `status:ready`
   issue is no reason to stop.
3. Claim it (workflow.md §2) and re-check assignees and claim comments for a race.
4. Read comments fully. If there is a **handoff comment**, continue from it (existing branch + draft PR)
   instead of starting fresh.

## 2. Branch
- New work: `git fetch origin` then create a worktree/branch `<type>/<issue>-<module>-<slug>` from
  `origin/main` (if this session already runs in a fresh worktree, just create the branch).
- Continuing a handoff: check out the existing branch and `git rebase origin/main`.

## 3. Load only the context you need
- Module card in `docs/architecture/modules.md` (owned tables, API, allowed deps, F-ID table).
- For each requirement ID in the issue: `grep -n "<ID>" docs/spec/00-INDEX.md`, then read the first listed
  chapter file (each table row starts with its ID). Diagrams and UI mockups: PNGs in `docs/spec/figures/`
  (linked in the chapter header). UI mockups are binding for layout and content.
- `grep -ril "<ID>\|<topic>" docs/decisions/ docs/architecture/decisions/` and `docs/glossary.md` for names.
- Existing code of the module (`src/main/java/de/immomaster/<module>/`) and the public APIs you will call.

## 4. Plan
Write a short plan (files, API changes, tests). If it touches anything outside the module or is unclear
per coordination.md §5/§10, stop and ask on the issue (`needs:decision` / `needs:human`). If the best
solution needs a **major change** (new library, module/dependency change, new pattern, build/rules change),
do not implement it: use the `propose-change` skill, then solve the issue within the current architecture
(or mark it blocked by the proposal). For bigger issues post the plan as an issue comment.

## 5. Implement
- Only inside the module (+ its templates, config, new migrations via `scripts/new-migration.sh`).
- Glossary names, `Money` for amounts, IDs across modules, `@Version`, `@Audited` where required,
  `@PreAuthorize` per role table, German UI text, Javadoc on public service methods.
- Tests per requirement with `@DisplayName("<ID>: …")`, covering the spec's edge cases.
- Commit in small steps: `feat(<module>): <what> (<IDs>)`.

## 6. Verify
```bash
git fetch origin && git rebase origin/main
./mvnw spotless:apply && ./mvnw verify
```
Fix failures at the cause. Never skip/disable tests or weaken `ModularityTests`/coverage rules.

## 7. Self-review
Run the `spec-checker` subagent (issue number + diff) and the `pr-reviewer` subagent. Fix real findings.

## 8. PR & merge
- Push, open a **draft** PR with the template filled (`Closes #$ARGUMENTS`, IDs, how tested).
- When CI is green: `gh pr ready <nr>`, then merge and check the merge as described in workflow.md §6 (PR merged,
  issue closed, CI on `main` green). Don't ask first. Exceptions: the user said not to merge or wants a review
  (then set issue label `status:review`, remove `status:in-progress`), or the PR needs the architecture owner's approval.
- Report to the user: PR link, merge and CI result on `main`, what was done, open points, anything that needs a human decision.
- Working through the open issues, not just this one? Continue with the next (workflow.md, "Which issue next?").

If you must stop before finishing, use the `handoff` skill.
