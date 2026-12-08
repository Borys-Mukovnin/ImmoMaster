# ImmoMaster

Property management web application (Hausverwaltung): properties, units, tenants, leases, rent ledger,
operating-cost settlement with PDF letters, reports and alerts. Project of team FA_24_1 (LF12).
Spec: [Pflichtenheft v1.0](docs/spec/Pflichtenheft_ImmoMaster_v1.0.pdf) ([chapter index](docs/spec/00-INDEX.md)).

**Status:** Release 1 is implemented; acceptance is on 11.12.2026
([test and acceptance protocol](docs/abnahme/abnahmeprotokoll.pdf), incl. known limitations).

Handover documents (German): [user guide](docs/anleitung/kurzanleitung.pdf) ·
[operations manual](docs/betrieb/betriebshandbuch.md) ·
[database documentation](docs/datenbank/datenbankdokumentation.md).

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

## Run locally

Needs Docker Desktop running (also for the tests). On Windows use Git Bash, or `mvnw.cmd` instead of `./mvnw`.

```bash
cp .env.example .env                                       # once; local defaults work as they are
```

**Development** (app on your machine, DB in Docker, hot reload via devtools):

```bash
docker compose up -d db
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev     # http://localhost:8080
./mvnw verify                                             # everything CI checks
```

No compose at all: `./mvnw spring-boot:test-run` starts the app with a throwaway PostgreSQL (Testcontainers).

**Whole stack like production** (PostgreSQL, app image, Caddy with HTTPS):

```bash
docker compose up -d --build                              # https://localhost (accept the certificate once)
docker compose logs -f app                                # follow the app log
docker compose down                                       # stop; add -v to also delete DB, PDFs, certificates
```

Log in with `IMMOMASTER_ADMIN_INITIAL_USER_LOGIN` / `_PASSWORD` from `.env`. The first administrator is
only created while no ADMIN account exists, so changing these values later has no effect.

| Problem | Fix |
|---|---|
| Port 5432 already in use (local PostgreSQL) | Set `DB_HOST_PORT=5433` in `.env` and run the app with `DB_URL=jdbc:postgresql://localhost:5433/immomaster` |
| Port 80/443 already in use (IIS, other proxy) | Set `HTTP_PORT` / `HTTPS_PORT` in `.env`, e.g. `8443` → `https://localhost:8443` |
| `password authentication failed` after changing `DB_PASSWORD` | The DB volume keeps the first password. Locally: `docker compose down -v` (deletes the data) |
| App keeps restarting: `Initial admin password must have at least 12 characters` | `IMMOMASTER_ADMIN_INITIAL_USER_PASSWORD` needs ≥ 12 characters (F-80) |

**On a server**, the values in `.env.example` must not be used. In `.env`, change every line marked `server:`:
`COMPOSE_FILE=docker-compose.yml` (so the DB port is not published), `DB_PASSWORD`, the admin password,
a newly generated `IMMOMASTER_COMMON_IBAN_ENCRYPTION_KEY` (keep a copy off the server) and `IMMOMASTER_DOMAIN`.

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

In short: take the `status:ready` issue with the highest priority (any module), claim it,
work in your own worktree inside that module, open a small PR, squash-merge once CI is green (review is optional). In Claude Code: `/implement-issue <nr>`.

## Repository layout

```
docs/spec/            Pflichtenheft (PDF + generated markdown chapters)
docs/abnahme/ anleitung/ betrieb/ datenbank/   handover documents
docs/architecture/    boundaries, modules
docs/decisions/       spec interpretations & module decisions
docs/process/         workflow, coordination, bootstrap
.claude/              shared Claude Code skills & subagents
.github/              issue/PR templates, CI, CODEOWNERS
scripts/              split-spec.mjs, new-migration.sh, check-migrations.sh, setup-github.sh
src/                  Spring Boot application, one package per module
```

## Updating the spec

New Pflichtenheft version: replace the PDF in `docs/spec/`, delete `docs/spec/figures/*.png`, and run
`node scripts/split-spec.mjs <pdf>`. Needs `pdftotext`; figure images are rendered if `pdftoppm` (poppler) is
installed. Commit PDF, chapters and figures in a `shared:` PR.
