# Workflow: from issue to merged PR

Every change, human or agent, follows this lifecycle. **GitHub is the single source of truth** for who
works on what. Rules for coordination and conflicts: [coordination.md](coordination.md).

```
issue (status:ready) → claim → branch + worktree → implement + test → ./mvnw verify
   → draft PR → self-check (spec-checker / pr-reviewer) → ready → squash merge (automatic) → check main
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

### Which issue next?

Time is short, so for the rest of R1 **anyone takes the next available issue, in any module**. Who leads the
module or is nominally assigned doesn't matter.

- **Available** = open, `release:R1` (or `module:infra`), `status:ready`, no open blockers, no `needs:decision` or
  `needs:human`. An assignee on a `status:ready` issue doesn't reserve it.
- **Not available** = `status:in-progress` or `status:review`: someone is working on it. Hands off, except for
  [stale claims](coordination.md#3-claiming-work--avoiding-duplicates).
- **Priority** (first difference decides):
  1. `type:bug`
  2. Unblocks the most open issues, directly or indirectly (count the `Blocked by #<nr>` references)
  3. Earlier in the [data-flow order](bootstrap.md#after-bootstrap)
  4. Lower issue number

  Work that the spec's fallback order would drop first ([modules.md](../architecture/modules.md), Release 1 scope) goes last.
- **Keep going:** when an issue is merged and checked (§6), take the next one without asking, until nothing is
  available or the user stops you. Only if the user asked for one specific issue, stop after it. Stuck on an issue?
  Set `needs:human`, do a [handoff](coordination.md#7-handoff-between-sessions) and take the next one.

```bash
gh issue list --label status:ready --state open --limit 100 --json number,title,labels,assignees,body
gh issue list --label status:blocked --state open --limit 100 --json number,title,body   # who waits for what
```

## 2. Claim

```bash
gh issue view 42 --json number,title,assignees,labels,state,body
# Only if it has the label status:ready. An assignee doesn't matter then: also add --remove-assignee <login>
gh issue edit 42 --add-assignee @me --add-label status:in-progress --remove-label status:ready
gh issue comment 42 --body "Claimed by <human> via <agent>. Branch: feat/42-lease-create-lease"
gh issue view 42 --json assignees,comments   # re-check: someone else claimed it too? See coordination.md §3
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
- When CI is green: `gh pr ready`, then merge and check the merge (§6), without asking first. Only if the user wants
  a review or wants to merge themselves: set `status:review` on the issue and stop there.
- Size: aim for under ~400 changed lines excluding tests. If it's bigger, split it.

## 6. Review & merge

- **Merge automatically.** Once CI is green and the self-check (§5) is done, the agent merges its own PR without
  asking, unless the user said otherwise ("don't merge", "get a review first"). No approval is needed.
  The human who ran the agent is responsible for the code in their PR.
- **Exception:** architecture change proposals (tier 3) and changes to the rule files are not merged without the
  architecture owner's approval ([tiers](../architecture/decisions/README.md#1-which-changes-need-a-proposal)).
- Want a second opinion? Ask the lead of the touched module. CODEOWNERS also requests leads automatically;
  those requests are for information and don't block the merge.
- Review focus: correctness vs. spec, boundaries, money handling, tests that actually assert the
  requirement. Agents may draft review comments.
- Address feedback with new commits (no force-push during review, unless rebasing on `main` is needed).
- Merge: **squash merge**, delete the branch. Merge conflict? Rebase (`/sync-branch`), wait for green CI, then merge.
  Never bypass a failing check.
- **Check the merge.** The work isn't done until all of this holds:

```bash
gh pr merge <pr> --squash --delete-branch
gh pr view <pr> --json state,mergeCommit          # state MERGED; trust this, not the exit code of the merge
gh issue view 42 --json state                     # CLOSED via "Closes #42" (unless the PR only covers a part)
gh run list --branch main --workflow CI --commit <merge-sha> --json databaseId,status,conclusion
gh run watch <run-id> --exit-status               # CI on main is green
```

- CI run on `main` cancelled? A newer merge replaced it, so check the newest run instead.
- CI on `main` red? Your merge broke it: fix it immediately or revert
  ([coordination.md §8](coordination.md#8-conflicts)). Someone else's: tell the user.
- Then clean up: `git worktree remove ../immomaster-42` (if it still exists). Report the merge and the CI result
  to the user.

## Definition of Done

- [ ] All acceptance criteria of the issue are met; requirement IDs listed in the PR.
- [ ] Tests exist for every implemented ID and assert the spec behaviour (incl. edge cases from the spec).
- [ ] `./mvnw verify` green locally and in CI (format, tests, Modulith, coverage, migrations).
- [ ] Only own module touched; hotspot changes went into a separate `shared:` PR.
- [ ] Public service methods have Javadoc; names follow the glossary; UI text German.
- [ ] Permissions enforced server-side per role table (modules.md).
- [ ] New/changed decisions recorded in `docs/decisions/`; foundational (tier-3) changes only with an accepted proposal.
- [ ] PR squash-merged and the merge checked (§6: PR merged, issue closed, CI on `main` green), branch + worktree removed.
