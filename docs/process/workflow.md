# Workflow: from issue to merged PR

Every change, human or agent, follows this lifecycle. **GitHub is the single source of truth** for who
works on what. Rules for coordination and conflicts: [coordination.md](coordination.md).

```
issue (status:ready) → claim → branch + worktree → implement + test → ./mvnw verify
   → draft PR → self-check (spec-checker / pr-reviewer) → ready → (optional review) → squash merge
```

## 1. Issues

- **One issue = one deliverable** that fits in one PR (≤ ~1 day of work). Bigger requirements get split
  (e.g. F-10 "entity + service" / "form + controller").
- Created from the templates in `.github/ISSUE_TEMPLATE/` (or with `/create-issues`). Every issue has:
  requirement IDs, module label, acceptance criteria, dependencies ("Blocked by #12").
- Labels:

| Group | Labels |
|---|---|
| Status | `status:ready`, `status:in-progress`, `status:blocked`, `status:review` |
| Module | `module:common`, `module:masterdata`, `module:lease`, `module:ledger`, `module:costs`, `module:settlement`, `module:reporting`, `module:document`, `module:admin`, `module:infra` |
| Type | `type:feature`, `type:bug`, `type:shared`, `type:api-request`, `type:chore`, `type:docs` |
| Release | `release:R1`, `release:R2` |
| Flags | `needs:decision` (spec/architecture question open), `needs:human` (agent is stuck) |

- Only issues with `status:ready` and **no open blockers** may be started.
- Dependencies: write `Blocked by #12` (or `Blocked by #12, #15`) in the issue body and label it `status:blocked`.
  When all blockers are closed, the **Auto-unblock** workflow switches it to `status:ready` and comments.
  Waiting for something without an issue number (e.g. a decision)? Keep `status:blocked`, no auto-unblock.

## 2. Claim

```bash
gh issue view 42 --json number,title,assignees,labels,state,body
# Only if it has NO assignee and label status:ready:
gh issue edit 42 --add-assignee @me --add-label status:in-progress --remove-label status:ready
gh issue comment 42 --body "Claimed by <human> via <agent>. Branch: feat/42-lease-create-lease"
gh issue view 42 --json assignees   # re-check: if someone else is assigned too, see coordination.md §3
```

## 3. Branch & worktree

- Branch name: `<type>/<issue>-<module>-<slug>` with type ∈ `feat`, `fix`, `shared`, `chore`, `docs`, `test`.
  Example: `feat/42-lease-create-lease`.
- Always branch from fresh `main`:

```bash
git fetch origin
git worktree add ../immomaster-42 -b feat/42-lease-create-lease origin/main
# Claude Code alternative: claude --worktree 42-lease-create-lease
```

## 4. Implement

1. Read the issue, the module card ([modules.md](../architecture/modules.md)), the spec chunk for the IDs
   (via [00-INDEX.md](../spec/00-INDEX.md)), and relevant [decisions](../decisions/).
2. Plan briefly in your session. For non-trivial work, post the plan as an issue comment, so the lead can
   object early.
3. Write the code **inside your module** (see AGENTS.md hard rules). Need something from another module?
   See [coordination.md §6](coordination.md#6-cross-module-needs).
4. Tests: unit tests for logic, integration tests (Testcontainers) for persistence/constraints/security.
   Name tests after the requirement: `@DisplayName("F-16: …")`.
5. Commit early and often on your branch:
   `feat(lease): validate occupancy on save (F-16)`. Conventional Commits, scope = module, IDs in
   parentheses, imperative mood, English.
6. Before pushing: `git fetch && git rebase origin/main`, then `./mvnw spotless:apply && ./mvnw verify`.

## 5. Pull request

```bash
git push -u origin feat/42-lease-create-lease
gh pr create --draft --fill --title "feat(lease): create lease with occupancy check (F-10, F-16)" --body-file <filled template>
```

- Open the PR **as draft early** (it shows others what you touch). Fill in the PR template: `Closes #42`,
  requirement IDs, how tested, screenshots for UI.
- Self-check: run the `spec-checker` and `pr-reviewer` subagents (Claude Code) or do the same checklist
  manually (`.claude/agents/*.md` describe them; any agent can follow them).
- When CI is green: `gh pr ready`, then merge, or ask for a review first (§6) and set `status:review` on the issue.
- Size: aim for under ~400 changed lines excluding tests. If it's bigger, split it.

## 6. Review & merge

- **Review is optional.** The author may merge without an approval once CI is green and the self-check (§5)
  is done. The human who ran the agent is responsible for the code in their PR.
- **Exception:** architecture change proposals (tier 3) and changes to the rule files still need the
  architecture owner's approval ([tiers](../architecture/decisions/README.md#1-which-changes-need-a-proposal)).
- Want a second opinion? Ask the lead of the touched module. CODEOWNERS also requests leads automatically;
  those requests are for information and don't block the merge.
- Review focus: correctness vs. spec, boundaries, money handling, tests that actually assert the
  requirement. Agents may draft review comments.
- Address feedback with new commits (no force-push during review, unless rebasing on `main` is needed).
- Merge: **squash merge** by the author once CI is green. Delete the branch.
  `gh pr merge --squash --delete-branch`
- After merge: `git worktree remove ../immomaster-42`. The issue closes via `Closes #42`.

## Definition of Done

- [ ] All acceptance criteria of the issue are met; requirement IDs listed in the PR.
- [ ] Tests exist for every implemented ID and assert the spec behaviour (incl. edge cases from the spec).
- [ ] `./mvnw verify` green locally and in CI (format, tests, Modulith, coverage, migrations).
- [ ] Only own module touched; hotspot changes went into a separate `shared:` PR.
- [ ] Public service methods have Javadoc; names follow the glossary; UI text German.
- [ ] Permissions enforced server-side per role table (modules.md).
- [ ] New/changed decisions recorded in `docs/decisions/`; foundational (tier-3) changes only with an accepted proposal.
- [ ] PR squash-merged (review optional, §6), branch + worktree removed.
