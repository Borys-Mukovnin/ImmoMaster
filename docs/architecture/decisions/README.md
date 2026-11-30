# Architecture decisions & change proposals (ACP)

This folder holds **foundational** rulings: accepted architecture decisions, open proposals and rejected
proposals. Only **foundational / breaking changes** (tier 3 below) need a proposal and the explicit
approval of the **architecture owner**. Everything else follows the normal workflow.

- **Architecture owner:** Borys (`@Borys-Mukovnin`).
- Spec interpretations and module-level decisions live in [docs/decisions/](../../decisions/) (module lead approves).

## 1. Which changes need a proposal?

**The test:** *Would this change force others to rewrite or adapt code that already exists, or change how
everyone builds the system?* If yes, it's tier 3 and needs an ACP. If no, just do it with the normal review.

| Tier | What | Process | Examples |
|---|---|---|---|
| **1 · Module-local** | Anything inside your own module that doesn't change its existing public API in a breaking way | Normal PR, module lead reviews | Internal design, refactoring inside the module, new entities/services/templates, own migrations, **adding** API methods/events, using an approved library in a new way inside the module |
| **2 · Shared, additive** | Touches shared files but **only adds**; nobody's existing code must change | `shared:` PR ([coordination.md §4](../../process/coordination.md#4-boundaries-and-hotspots)), one lead reviews (rule files: owner reviews) | **New library used only inside your module** (say in the PR which module and why); new helper or value type in `common`; config/Docker tweaks; new skill or script; clarifying docs or rules; patch/minor version bumps |
| **3 · Foundational / breaking** | Changes the foundation others already build on | **ACP + explicit owner approval before implementing** | see table below |

### Tier 3 (needs an ACP)

| Category | Examples |
|---|---|
| Frameworks & core libraries | Replacing or removing a framework/library others use (e.g. Thymeleaf → React, JPA → jOOQ); major version upgrades (Spring Boot, Hibernate, Java); making a library a **project-wide convention** (e.g. "use Lombok/MapStruct everywhere") |
| Module structure | New/removed/renamed module; changing the allowed-dependency table (`package-info.java`); moving a responsibility between modules |
| Cross-cutting conventions | Changing how existing code must work: money/rounding handling, ID strategy, migration rules, error handling model, security/authorization model, calls-vs-events communication, transaction strategy |
| Breaking shared APIs | Changing or removing existing public types/methods in `common` or ports that other modules already use |
| Quality gates | Lowering coverage thresholds, weakening/removing the Modulith test, Spotless, migration checks or CI jobs |
| Spec deviation | Deviating from the spec's technology decisions (2.1.2). **Also needs a formal change request (Änderungsantrag, spec 4.6.6)** to the customer |
| Large refactors | Changes to the internals of ≥ 2 other modules at once; renaming glossary terms already used in code |

**Libraries specifically:** a new library may be added in a normal PR (tier 2) as long as it is **used only
inside the module that adds it** (or only in tests). Using it in `common` or across modules, or replacing
an existing approach with it, is tier 3.

When unsure between tier 2 and 3, ask on the issue (`needs:decision`, @mention the owner). That takes 2 minutes.

## 2. Lifecycle of a proposal

```
idea → proposal PR (Status: proposed) → discussion in PR → owner decides
     → accepted: owner sets Status: accepted + Approved by → merge → implementation issues → implementation PRs
     → rejected: owner sets Status: rejected + reason      → merge (kept as record, so it isn't re-proposed)
```

1. **Propose:** create `docs/architecture/decisions/YYYY-MM-DD-<slug>.md` from [TEMPLATE.md](TEMPLATE.md) with
   `Status: proposed`. Branch `proposal/<slug>`. The PR contains **only** the proposal file. Title
   `proposal: <summary>`, label `type:proposal`. CODEOWNERS requests the owner's review automatically.
   (Claude Code: `/propose-change <topic>`.)
2. **Keep working** on your current issue **within the current architecture**. Never implement the
   proposal speculatively in a branch that will be merged. A throwaway spike branch is fine as evidence.
3. **Discuss** in the PR. Other leads comment on the impact for their modules.
4. **Decide** (owner only, explicitly): set the status line to `accepted` or `rejected`, fill
   `Approved by` / `Decision notes`, approve, merge. (Claude Code: `/review-proposals`, user-invoked; it never
   decides without the owner's explicit instruction.)
5. **Implement:** issues and PRs reference it with a line `Proposal: docs/architecture/decisions/<file>.md`
   in the PR description. CI checks that the file is **accepted on `main`**.

Statuses: `proposed` · `accepted` · `rejected` · `withdrawn` (by author) · `superseded by <file>`.
Accepted decisions are never rewritten. Change them via a new proposal that supersedes them.

## 3. Enforcement

| Layer | What it does |
|---|---|
| `AGENTS.md` hard rule 12 | Agents write a proposal instead of implementing tier-3 changes |
| CI job **Architecture guard** (`scripts/check-architecture-guard.sh`) | Detects the typical tier-3 *signatures* (below) and fails unless the PR description references an ACP accepted on `main` |
| `.github/CODEOWNERS` | The owner reviews the files where tier-3 changes show up, plus the team rule files |
| `pr-reviewer` subagent | Flags tier-3 changes that CI can't see (e.g. a new pattern introduced inside module code) |

**What the CI guard flags.** Only *modifications or deletions* of foundations. Pure additions pass:

- `pom.xml`: existing lines changed or removed (framework/version/plugin/quality-gate change). **Added**
  dependencies pass (tier 2).
- Existing `package-info.java` (module dependency table), `ModularityTests.java`, the application class
  `de/immomaster/*.java`: changed or deleted.
- New top-level package under `de/immomaster/` (= a new module).
- `docs/architecture/overview.md`, existing files in `docs/architecture/decisions/` (outside a proposal-only PR),
  `.github/workflows/**`, `scripts/check-*.sh`: changed or deleted.

**False positive** (e.g. a patch version bump changes a line in `pom.xml`, or a typo fix in overview.md)?
Add `Proposal: not-needed (<reason>)` to the PR description. The owner, as code owner of these files,
confirms it in review.

## 4. Before proposing

- `grep -ril "<topic>" docs/architecture/decisions/`: maybe it was already **accepted** (use it) or
  **rejected** (only re-propose with substantially new arguments and say what changed).
- Check the spec (2.1.2 technology decisions, 3.x non-functional requirements). The customer approved them.
