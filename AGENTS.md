# AGENTS.md: ImmoMaster

Instructions for **every** AI coding agent (Claude Code, Cursor, Codex, Copilot, …) and every human
working in this repo. Read this file fully before your first change. It is short on purpose; details
live in the linked docs, so read only the ones your task needs.

## Starting a session

If the user opens a session **without a concrete task** ("hi", "start", "what should I do?", "what am I
responsible for?"), run the **session-start routine** in [docs/process/onboarding.md](docs/process/onboarding.md#2-session-start-routine-for-agents)
(Claude Code: `/start`). Identify the user from the team roster, check the project state on GitHub,
brief them, and propose one next step. Don't change anything before they confirm.

## What we are building

ImmoMaster: a web app for a property management company (Hausverwaltung). It handles properties,
units, tenants, leases, the rent ledger, operating-cost settlement (Betriebskostenabrechnung) with
PDF letters, reports and alerts. It replaces an Excel solution, and results must match the Excel
reference values for 2025.

- Team of 4 humans + agents. **Release 1 implementation: 30.11.–07.12.2026, acceptance on 11.12.2026.**
  Only R1 functions are in scope (list in [docs/architecture/modules.md](docs/architecture/modules.md)).
  Do not build R2/R3 features, but don't block them either.
- The spec (Pflichtenheft, German) is the source of truth: [docs/spec/00-INDEX.md](docs/spec/00-INDEX.md).

## Stack

Java 21 · Spring Boot 4.x · Spring MVC + Thymeleaf 3.1 + Bootstrap 5.3 (server-side rendering, no SPA)
· Spring Data JPA / Hibernate 7 + Envers · PostgreSQL 17 · Flyway · Spring Security (form login, BCrypt,
CSRF, roles) · Spring Modulith (module boundaries) · OpenHTMLtoPDF · Apache Commons CSV · Maven ·
JUnit 5, AssertJ, Mockito, Testcontainers · Docker Compose + Caddy · GitHub Actions.

## Commands

> Valid once the bootstrap task (B-1) has created the Maven project. On Windows use Git Bash or `mvnw.cmd`.

| Purpose | Command |
|---|---|
| Full check (**run before every PR**) | `./mvnw verify` (format check, tests, module boundaries, coverage) |
| Auto-format (Google Java Style) | `./mvnw spotless:apply` |
| Run one test class | `./mvnw test -Dtest=LeaseServiceTest` |
| Start DB for local dev | `docker compose up -d db` |
| Run app locally | `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` (needs `docker compose up -d db`) |
| Run app with throwaway DB | `./mvnw spring-boot:test-run` (PostgreSQL via Testcontainers, no compose needed) |
| Whole stack like production | `docker compose up -d --build` |
| New Flyway migration file | `scripts/new-migration.sh <module> <description>` |
| Check migrations | `scripts/check-migrations.sh` |

Docker must be running for tests (Testcontainers).

## Repo map

```
AGENTS.md / CLAUDE.md       ← you are here
docs/spec/                  Pflichtenheft split into chapters (generated, read-only) + the PDF
docs/glossary.md            German spec term → English code name. Use these names, don't invent new ones
docs/design/                binding UI/UX rules: foundations, components, pages
docs/architecture/          overview.md (rules), modules.md (module cards, owners, F-IDs, dependencies)
docs/architecture/decisions/  architecture decisions + change proposals (ACP); owner approval required
docs/decisions/             spec interpretations & module-level decisions (lead approval)
docs/process/               workflow.md (task lifecycle), coordination.md (multi-agent rules), bootstrap.md
src/main/java/de/immomaster/<module>/     one package per module (see below)
src/main/resources/db/migration/          Flyway SQL (timestamped, append-only)
src/main/resources/templates/<module>/    Thymeleaf templates per module
.claude/skills/, .claude/agents/          shared workflows (they only reference docs/process/*)
scripts/                    helper scripts (spec split, migration helpers, GitHub setup)
```

Modules: `common`, `masterdata`, `lease`, `ledger`, `costs`, `settlement`, `reporting`, `document`, `admin`.

## Before you change anything

1. **Have a GitHub issue and claim it**, then work on its branch in your own worktree/clone. See
   [docs/process/workflow.md](docs/process/workflow.md). No issue means no work, and you never work on `main`.
   No issue given? Take the available one with the highest priority, **in any module and whoever is nominally
   assigned**, and continue with the next when it's merged
   ([which issue next](docs/process/workflow.md#which-issue-next)). Only `status:in-progress` and `status:review` are taken.
2. Read the **module card** for your module in [docs/architecture/modules.md](docs/architecture/modules.md).
3. Look up the requirement IDs from the issue (`grep -n "F-22" docs/spec/00-INDEX.md`) and read only
   those spec chapters. Each table row starts with its ID. Diagrams and UI mockups are PNGs in
   `docs/spec/figures/`, linked from the chapter header. The UI mockups are binding.
4. Check [docs/decisions/](docs/decisions/) and [docs/architecture/decisions/](docs/architecture/decisions/)
   for decisions touching your topic.

## Hard rules

1. **Stay inside your module** (= the module named in your issue, whoever leads it). Only edit
   `de.immomaster.<your-module>`, `templates/<your-module>/`, your module's migrations and tests. Anything else
   is a **hotspot** or another module, so follow [docs/process/coordination.md](docs/process/coordination.md).
2. **Cross-module access only via the other module's public API** (top-level package: services, records,
   events). Never touch another module's `internal`/`web` packages, entities or repositories. The
   allowed dependency directions are fixed in [docs/architecture/overview.md](docs/architecture/overview.md)
   and checked by a Spring Modulith test. **Never weaken that test.**
3. **No JPA relations across modules.** Reference other modules' records by ID (`Long propertyId`).
4. **Money is always `Money`/`BigDecimal`, never `double`/`float`.** DB: `NUMERIC(14,2)`, intermediate
   values `NUMERIC(24,10)`. Round only on output/booking (R-12, R-14).
5. **Flyway migrations are append-only.** Never edit or delete a migration that is on `main`. New files
   are named by timestamp via `scripts/new-migration.sh`, never by sequential number. A module only
   creates/alters **its own tables**.
6. **Names come from [docs/glossary.md](docs/glossary.md)**: English in code, DB, commits and docs.
   **UI text is German** (the spec requires a German UI). Put it directly in the module's templates or
   validation annotations, not in a shared `messages.properties`.
7. **Every requirement you implement gets tests**, named with the ID, e.g.
   `@DisplayName("F-16: rejects overlapping occupancy")`. Settlement engine coverage ≥ 90%, overall ≥ 60%.
8. **`./mvnw verify` must pass locally before you open or update a PR.** Don't disable, skip or `@Disabled`
   tests to make it pass. Fix the cause or ask.
9. **Small PRs, one issue each** (aim for under ~400 changed lines excluding tests). Branch from fresh
   `main`, rebase often, squash-merge.
10. **Spec unclear or contradictory?** Don't guess silently. Follow the "ambiguity" procedure in
    [coordination.md](docs/process/coordination.md#5-spec-ambiguities-and-decisions): ask on the issue,
    and record the answer in `docs/decisions/`.
11. **Never commit secrets**, real personal data, or `.env`. Test data is synthetic or from the spec's
    reference examples.
12. **Foundational changes are proposed, never just implemented.** If a change would force others to
    rewrite existing code or change how everyone builds the system, write an **Architecture Change
    Proposal** and keep working within the current architecture. Examples: replacing/removing a framework,
    a major version upgrade, a project-wide library convention, module structure or dependency changes,
    changed cross-cutting conventions, breaking `common` APIs, weaker quality gates, refactors across
    modules. See the [tiers](docs/architecture/decisions/README.md#1-which-changes-need-a-proposal);
    Claude Code: `/propose-change`. Only the architecture owner can accept it. Additive changes (e.g. a
    library used only inside your module) do **not** need a proposal.
13. **Do not change** `AGENTS.md`, `CLAUDE.md`, `docs/architecture/`, `docs/process/`, `.claude/`,
    `.github/`, `scripts/` or the generated `docs/spec/` files as a side effect of a feature.

## UI and design (binding)

Before you touch a template, CSS, JS or a slide, read [docs/design/README.md](docs/design/README.md) and follow
it strictly: design tokens only, no `<style>` or `style=` in templates, shared layout, Lato 400/700, light and
dark theme. `DesignRulesTests` enforces the core rules; never weaken it.

## Code conventions (short)

- Module package layout: `de.immomaster.<module>` (public API: `*Service` classes/interfaces, `record` DTOs,
  `*Event` records) · `.internal` (entities, repositories, service implementations) · `.web` (controllers,
  form objects). Details: [overview.md](docs/architecture/overview.md#4-inside-a-module).
- Constructor injection only. `@Transactional` on service methods, not controllers.
- Aggregate roots have `@Version` (optimistic locking, F-85). Audited entities get `@Audited` (F-81).
- Javadoc on every public service method (spec requirement). Comments explain *why*, not *what*.
- Tests: unit tests for logic (plain JUnit + AssertJ); `@SpringBootTest` + Testcontainers for
  repositories, constraints and security. Spec reference values live in `src/test/resources/reference-2025/`.

## When you are done or must stop

- Done: follow the Definition of Done in [workflow.md](docs/process/workflow.md#definition-of-done). Unless the
  user says otherwise, **merge your PR yourself** once CI is green, then check that it merged correctly and CI on
  `main` is green ([workflow.md §6](docs/process/workflow.md#6-review--merge), including the exceptions).
- Stopping mid-task: push the branch, open/keep a **draft PR**, and post a **handoff comment** on the issue
  ([template](docs/process/coordination.md#7-handoff-between-sessions)). The next agent must be able to
  continue from GitHub alone.
