# Coordination: how parallel agents and humans avoid collisions

Agents in different sessions and on different machines **cannot talk to each other directly**. They
coordinate through shared, persistent places: GitHub and the repo. This document defines those places,
the boundaries, and what to do when things collide.

## 1. Principles

1. **GitHub is the message bus.** Status, claims, questions, handoffs and reviews live in issues and PRs.
   Anything said only in a chat or a local session is lost to every other agent.
2. **The repo holds durable knowledge.** Rules (`AGENTS.md`, `docs/architecture`, `docs/process`), names
   (`docs/glossary.md`) and decisions (`docs/decisions/`) are in Git.
3. **Never keep status in repo files** (no `STATUS.md`, `TODO.md`, progress logs). Every agent editing the
   same file causes a merge conflict on every branch. Status belongs in GitHub.
4. **Unique names instead of sequential numbers** in shared namespaces (migrations, decisions), so parallel
   branches never collide.
5. **Boundaries over communication.** If everyone stays inside their module and only uses public APIs,
   very little coordination is needed at all.

## 2. Communication channels

| What | Where | Who reads it |
|---|---|---|
| Task definition, acceptance criteria | Issue body | Everyone |
| "I'm working on this" | Assignee + `status:in-progress` + claim comment | Agents before claiming |
| Progress, plan, questions about a task | Issue comments | Lead, next agent |
| What changed and why | PR description + commits | Reviewer |
| Handoff when stopping mid-task | Issue comment ([template](#7-handoff-between-sessions)) + draft PR | Next agent |
| Spec/architecture question that blocks | Issue comment + label `needs:decision` + @mention of the lead | Lead / team |
| Answer that matters beyond this task | New file in `docs/decisions/` | Everyone, forever |
| Request for another module's API | New issue `type:api-request` in that module | That module's lead |
| Urgent human coordination | Team chat. **Then summarize the outcome on the issue.** | Humans |

Useful commands for agents:
```bash
gh issue list --label "status:in-progress" --json number,title,assignees,labels   # who works on what
gh pr list --state open --json number,title,headRefName,files                      # what is being changed
gh issue list --label "module:lease" --state open                                  # backlog of a module
```

## 3. Claiming work & avoiding duplicates

- Claim before writing code ([workflow.md §2](workflow.md#2-claim)). Never start an issue that is
  `status:in-progress` or `status:review`, unless its assignee hands it over in a comment. A `status:ready` issue is
  free for anyone, whatever its module or assignee ([which issue next](workflow.md#which-issue-next)).
- **Race condition:** if after claiming you see two assignees or another fresh claim comment (your
  own account may run several sessions), the claim comment with the earlier timestamp wins. The other agent unassigns itself, comments "backing off", and picks something else.
- **No issue for what you want to do?** Create one first (template), then claim it. Before creating, search
  for duplicates: `gh issue list --search "F-22 in:title,body" --state all`.
- **Stale claims:** an issue `status:in-progress` with no commit/comment for **24 h** may be taken over
  after asking the assignee on the issue (and in team chat) and waiting ~2 h for an answer.
- Within one machine: one worktree per issue; never two sessions on the same branch (§9).

## 4. Boundaries and hotspots

### What you may edit freely (in a feature PR)
- `src/main/java/de/immomaster/<module>/**` of the module named in your issue
- `src/main/resources/templates/<module>/**`, `src/main/resources/config/<module>.yml`
- **New** migration files for your module's tables
- `src/test/**/<module>/**` and `src/test/resources/<module>/**`
- Adding terms used only by your module to `docs/glossary.md`

### Hotspots: shared files that need a `shared:` PR
| Hotspot | Why |
|---|---|
| `pom.xml`, `mvnw*`, `.mvn/` | Everyone's build |
| `src/main/resources/application*.yml` | Global config (module config goes in `config/<module>.yml`) |
| `de.immomaster.common/**` | Used by every module |
| `ImmoMasterApplication.java`, any `package-info.java` dependency list | Architecture |
| `templates/layout/**`, `static/css/**`, `static/js/**` | Every page |
| Spring Security config (`admin.internal.security`) | Every request |
| Any existing migration file | Immutable once on `main` |
| `docker-compose.yml`, `Dockerfile`, `Caddyfile`, `.env.example` | Everyone's environment |
| `AGENTS.md`, `CLAUDE.md`, `docs/architecture/**`, `docs/process/**`, `.claude/**`, `.github/**`, `scripts/**` | Rules for all agents |
| `docs/spec/*.md` | Generated, so re-run `scripts/split-spec.mjs` instead |

### `shared:` PR protocol
1. Separate branch `shared/<issue>-<slug>`, **only** the hotspot change, as small as possible.
2. Label `type:shared`; title `shared(<area>): …`; explain who is affected.
3. Announce it in team chat ("shared PR #57 adds `DateRange.overlaps`").
4. Review is optional ([workflow.md §6](workflow.md#6-review--merge)); changes to the rule files need the
   architecture owner's approval. Merge it **fast**: shared PRs block others.
5. After merge, everyone rebases (`/sync-branch`).
6. While you wait, you may stack your feature branch on the shared branch. Rebase it onto `main` once the
   shared PR is merged.

## 5. Spec ambiguities and decisions

The spec is binding, but it has gaps and contradictions. Procedure:

1. **Search first:** `grep -ril "<ID or keyword>" docs/decisions/`, the spec chapter, the figure images (`docs/spec/figures/`) and
   [glossary](../glossary.md). Many "ambiguities" are answered in 1.4 (E-xx decisions) or 2.1.5/2.1.6.
2. **Still unclear and it changes behaviour?** Comment on the issue: quote the spec location, list the
   options, recommend one. Add label `needs:decision`, @mention the module lead.
3. **Don't block:** continue with parts that don't depend on it, or implement the recommended option behind
   a clearly named method and add a `// DECISION PENDING #<issue>` comment.
4. **Once decided:** add `docs/decisions/YYYY-MM-DD-<slug>.md` (type: spec) in the same PR, remove the
   label, and remove the `DECISION PENDING` comment.
5. Agents **never** silently pick an interpretation for money calculations, legal deadlines (BGB), rounding
   or permissions. These always go through step 2.

## 6. Cross-module needs

You need something from another module that its public API doesn't offer yet:

| Situation | Do this |
|---|---|
| Missing read method / DTO field in a **lower** module | Open `type:api-request` issue in that module describing the signature. Small additions may be implemented by you in a **separate small PR**; tell the module's lead (interface-first, see below). |
| Need a reaction in a **higher** module when something happens in yours | Publish an event in your own module (your API, no permission needed). The higher module's lead decides about the listener. |
| Lower module needs an answer from a higher one | Add a new port in `common` via a `shared:` PR (additive, tier 2) and tell the leads of both modules. Changing an existing port is tier 3 (proposal). |
| You'd need a dependency the table forbids | Stop. Write an **Architecture Change Proposal**; continue within the current rules meanwhile. |

**Interface-first pattern** (lets two modules work in parallel):
1. Land a tiny PR with just the API: interface/method signature + records + Javadoc, plus a stub
   implementation (`throw new UnsupportedOperationException("TODO #<issue>")`) and a test-double-friendly design.
2. After merge, the consumer codes against the interface (mock it in unit tests) while the provider implements it.

## 7. Handoff between sessions

When a session ends before the issue is done (context full, end of day, switching tasks):

1. Commit WIP (`wip(<module>): …` is fine on your branch), `git push`.
2. Make sure a **draft PR** exists.
3. Post on the issue (use `/handoff` in Claude Code):

```markdown
## Handoff: <date time>, <human>/<agent>
**Branch / PR:** feat/42-lease-create-lease · #61 (draft)
**Done:** - …
**Next steps (in order):** 1. … 2. …
**Open questions / blockers:** - … (link decision issues)
**Gotchas:** - e.g. "local DB needs reset after rebase", "test X flaky because …"
**Verify state:** `./mvnw verify` → green / failing in <test> (why)
```

4. Keep yourself assigned if you will continue. Otherwise unassign, set `status:ready`, and say so in the handoff.

The next agent starts by reading the issue incl. all comments, the draft PR diff, then continues.

## 8. Conflicts

### Git merge conflicts (during rebase)
- **Rebase, don't merge `main` into your branch:** `git fetch && git rebase origin/main` (`/sync-branch`).
- Resolve by ownership:
  - Files of **your module**: combine both sides carefully.
  - Files of **another module or hotspots**: take `main`'s version, then re-apply your intent only if it was
    a legitimate change (it should have been a separate `shared:` PR anyway).
  - Generated files (`docs/spec/*.md`): take `main`, re-run the generator if needed.
- After resolving: `./mvnw verify`. A clean textual merge can still be semantically broken.
- Push with `git push --force-with-lease` (own branch only; **never** to `main`).
- Unsure how to resolve a conflict in someone else's code? Stop and ask (`needs:human`).

### Migration conflicts
- **Same version** (same second) as a file on `main`: rename **your unmerged** file with a new timestamp
  (`scripts/new-migration.sh` again, move content).
- **Schema overlap** (both branches alter the same table): only the owning module may alter its tables. If
  that happened, the non-owner change is wrong, so move it into an `api-request`/owner PR.
- Never "fix" a conflict by editing a merged migration.

### Semantic conflicts (both changes fine alone, broken together)
- CI on `main` catches most of them. If `main` is red: whoever's merge broke it fixes it **immediately**
  or reverts (`gh pr revert` / `git revert`). A red `main` blocks all four people.

### Duplicate work (two PRs do the same thing)
- The more complete PR wins. The other is closed with a comment linking the
  winner. Useful parts get picked into a follow-up. Root cause is almost always a missing claim, so
  check §3.

### Disagreements (design, interpretation)
- Inside one module: the lead decides. Between modules: the leads involved decide together; if no
  agreement, team majority (spec: "Entscheidungen fallen gemeinsam per Mehrheit"). Record it in
  `docs/decisions/`.

## 9. Parallel sessions on one machine

- **One session ↔ one issue at a time ↔ one branch ↔ one worktree** (`../immomaster-<issue>`).
- Each worktree runs its own app/tests. Testcontainers gives each test run its own DB, so parallel
  `./mvnw verify` works. For `spring-boot:run` in two worktrees, use a different port:
  `-Dspring-boot.run.arguments=--server.port=8081`.
- A good split for one person: session A implements a feature, session B writes reference tests or works
  on an independent issue of the same module. Don't run two sessions in the **same files**.
- Subagents within a session (research, review, test generation) are fine. Only the main session commits.

## 10. When an agent must stop and ask a human

Stop, comment on the issue, and set `needs:human` when:
- the change would touch another module's internals, a hotspot, or the dependency table;
- the spec is ambiguous about money, rounding, legal deadlines or permissions (§5);
- tests fail and the fix would mean changing/deleting existing tests of someone else;
- a merge conflict involves someone else's logic you don't understand;
- the change looks foundational (tier 3, see §12): write a proposal instead of implementing it;
- anything involves real personal data, secrets or credentials.

## 11. Human rhythm (suggested)

- **Daily 10-min sync** (or async in chat): what merged, what's in progress, blockers, open `needs:decision`.
- **Reviews are optional.** If a teammate asks you for one, answer within half a day.
- **Keep `main` green** and releasable. It's the demo for 11.12.

## 12. Foundational change proposals

Only changes that would force others to rewrite existing code, or change how everyone builds the system
(tier 3: framework replacement, major upgrades, module structure, cross-cutting conventions, breaking
`common` APIs, weaker quality gates, cross-module refactors), need an **Architecture Change Proposal** in
`docs/architecture/decisions/` and the architecture owner's explicit approval before implementation.
Additive changes (new library used only in your module, new helpers, new API methods) follow the normal
workflow. Tiers and process: [docs/architecture/decisions/README.md](../architecture/decisions/README.md).
