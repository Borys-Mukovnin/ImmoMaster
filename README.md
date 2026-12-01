# ImmoMaster

Property management web application (Hausverwaltung): properties, units, tenants, leases, rent ledger,
operating-cost settlement with PDF letters, reports and alerts. Project of team FA_24_1 (LF12).
Spec: [Pflichtenheft v1.0](docs/spec/Pflichtenheft_ImmoMaster_v1.0.pdf) ([chapter index](docs/spec/00-INDEX.md)).

**Status:** setup phase. The Maven project is created in bootstrap task B-1 ([docs/process/bootstrap.md](docs/process/bootstrap.md)).

## Stack

Java 21 · Spring Boot 4 · Thymeleaf + Bootstrap 5.3 · Spring Data JPA/Hibernate 7 + Envers · PostgreSQL 17 ·
Flyway · Spring Security · Spring Modulith · OpenHTMLtoPDF · Maven · JUnit 5 + Testcontainers ·
Docker Compose + Caddy · GitHub Actions.

## Getting started (team members)

1. Prerequisites: Git, JDK 21 (Temurin), Docker Desktop, GitHub CLI (`gh auth login`), your AI agent
   (Claude Code recommended; any agent that reads `AGENTS.md` works).
2. `gh repo clone Borys-Mukovnin/ImmoMaster && cd ImmoMaster`
3. Open your agent in the folder (`claude`) and type **`/start`**. It tells you what you're responsible for,
   what's waiting for you and what to do next. Other agents: *"Start the session per docs/process/onboarding.md"*.

Full onboarding + command cheat sheet: [docs/process/onboarding.md](docs/process/onboarding.md).

```bash
# after bootstrap B-1/B-2:
docker compose up -d db
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # http://localhost:8080
./mvnw verify                                             # everything CI checks
```

## How we work

| Read | Why |
|---|---|
| [AGENTS.md](AGENTS.md) | Rules for every agent and human: **start here** |
| [docs/process/workflow.md](docs/process/workflow.md) | Issue → claim → branch → PR → review → merge |
| [docs/process/coordination.md](docs/process/coordination.md) | Parallel work: communication, hotspots, conflicts, handoffs |
| [docs/architecture/overview.md](docs/architecture/overview.md) | Module boundaries & technical rules |
| [docs/architecture/modules.md](docs/architecture/modules.md) | Module cards: leads, requirements, tables, APIs |
| [docs/glossary.md](docs/glossary.md) | German spec term → English code name |
| [docs/architecture/decisions/](docs/architecture/decisions/README.md) | Architecture decisions & **change proposals** (owner approval) |
| [docs/decisions/](docs/decisions/) | Spec interpretations & module-level decisions |

In short: pick a `status:ready` issue, claim it, work in your own worktree inside your module, open a small
PR, get one review from the module lead, squash-merge. In Claude Code: `/implement-issue <nr>`.

## Repository layout

```
docs/spec/            Pflichtenheft (PDF + generated markdown chapters)
docs/architecture/    boundaries, modules
docs/decisions/       spec interpretations & module decisions
docs/process/         workflow, coordination, bootstrap
.claude/              shared Claude Code skills & subagents
.github/              issue/PR templates, CI, CODEOWNERS
scripts/              split-spec.mjs, new-migration.sh, check-migrations.sh, setup-github.sh
src/                  (after B-1) Spring Boot application, one package per module
```

## Updating the spec

New Pflichtenheft version: replace the PDF in `docs/spec/`, delete `docs/spec/figures/*.png`, and run
`node scripts/split-spec.mjs <pdf>`. Needs `pdftotext`; figure images are rendered if `pdftoppm` (poppler) is
installed. Commit PDF, chapters and figures in a `shared:` PR.
