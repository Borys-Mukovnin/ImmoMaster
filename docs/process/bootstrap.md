# Bootstrap (Phase 0): the walking skeleton

The repo starts with rules and docs only. These tasks create the runnable skeleton that all feature work
builds on. **B-1 blocks everything; B-2 … B-6 run in parallel after B-1.** Target: done on day 1–2 of the
implementation phase. Each task becomes one GitHub issue (`module:infra` or `module:common`,
`release:R1`), created by `scripts/setup-github.sh --bootstrap-issues` or `/create-issues bootstrap`.

Suggested owners follow the spec's focus areas; anyone may take them.

---

## B-1 Maven project skeleton (blocks all) · suggested: Borys

Create via Spring Initializr (Spring Boot **4.x latest stable**, Java 21, Maven, group `de.immomaster`,
artifact `immomaster`, package `de.immomaster`), then add the build plugins.

- Dependencies: Web (Spring MVC), Thymeleaf, Validation, Security, Data JPA, Flyway (+
  `flyway-database-postgresql`), PostgreSQL driver, Spring Modulith (core + JDBC event registry, table via Flyway + test),
  Hibernate Envers, Thymeleaf Spring Security extras, Testcontainers (PostgreSQL, JUnit), Spring Boot
  Testcontainers, Spring Boot DevTools (dev only). Add later in the module that needs them: OpenHTMLtoPDF
  (document), Apache Commons CSV (admin import). Bootstrap 5.3 as a static file or webjar (decide in B-6).
- Plugins:
  - **Spotless** with google-java-format (Google Java Style, spec 3.8); `spotless:check` bound to `verify`.
  - **JaCoCo** with `check` in `verify`: `de.immomaster.settlement.engine*` LINE ≥ 0.90, bundle LINE ≥ 0.60.
  - Maven Wrapper (`mvnw`, `mvnw.cmd`).
- Packages: one per module, each with `package-info.java`:
  `@org.springframework.modulith.ApplicationModule(displayName = "...", allowedDependencies = {...})`
  exactly per [overview.md §2](../architecture/overview.md#2-allowed-dependencies-between-modules).
  `common` is marked as a shared module (`@ApplicationModule(type = ApplicationModule.Type.OPEN)` or listed in
  `@Modulithic(sharedModules = "common")` on the application class, whichever the Modulith version supports).
- Test `ModularityTests`: `ApplicationModules.of(ImmoMasterApplication.class).verify()`.
- Test `ApplicationStartsTests`: `@SpringBootTest` with Testcontainers PostgreSQL 17 (`@ServiceConnection`).
- `application.yml` with `spring.config.import` of `optional:classpath:config/<module>.yml` for all 9 modules
  and empty placeholder files; `application-dev.yml` (local DB on `localhost:5432`, `spring.flyway.out-of-order=true`).
- **Done when:** `./mvnw verify` is green locally and in CI; Modulith test passes with the 9 empty modules.

## B-2 Docker & local environment · suggested: Lukas

- `Dockerfile` (multi-stage: Temurin 21 JDK build → JRE runtime, non-root user).
- `docker-compose.yml`: `db` (postgres:17, volume, healthcheck), `app` (depends on healthy db, PDF volume),
  `caddy` (TLS termination, reverse proxy to app). `Caddyfile`. `.env.example` with all variables
  (DB credentials, IBAN encryption key, admin bootstrap password). No real secrets.
- README "Run locally" section verified on Windows (Docker Desktop) by one other team member.
- **Done when:** `docker compose up -d --build` starts the stack; app reachable via Caddy; `docker compose
  up -d db` + `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` works.

## B-3 CI green & GitHub protection · suggested: Borys

- `.github/workflows/ci.yml` already exists; verify it runs `./mvnw verify` and
  `scripts/check-migrations.sh` on PRs and pushes to `main`.
- Branch protection on `main` (via `scripts/setup-github.sh`): PR required, 1 approval, CI required,
  CODEOWNERS review, linear history (squash).
- Fill `.github/CODEOWNERS` with GitHub handles.
- **Done when:** a test PR is blocked until CI is green and approved.

## B-4 Baseline schema (Flyway) from ER model · suggested: Rawand

- From spec 2.3 (ER diagrams [figure 3](../spec/figures/fig-03-p23.png) and [figure 4](../spec/figures/fig-04-p24.png), class diagram
  [figure 5](../spec/figures/fig-05-p27.png), entity tables and status models in [02.3-datenmodell.md](../spec/02.3-datenmodell.md)). Note: the
  ER model says all tables also have `erstellt_am/von`, `geaendert_am/von`, `version`. Create: all **R1
  tables**, one migration per module, timestamps ordered so referenced tables come first
  (masterdata → lease → ledger → costs → settlement → admin). Names from [glossary.md](../glossary.md),
  ownership per [modules.md](../architecture/modules.md).
- Constraints from the spec: UNIQUEs, CHECKs (e.g. `50 ≤ heating_consumption_share ≤ 70`, share
  `0 < share ≤ 1`), exclusion constraint on occupancy (`btree_gist` + `daterange`) for apartments with share 1,
  `NUMERIC(14,2)` money, `version` columns, Envers `revinfo` + `*_aud` tables for audited entities.
- Seed migration for reference data: BetrKV cost types 1–17, allocation keys (NHN, MSE, PNZ, AWE, AGT,
  WVZ, FEST), default system parameters, roles.
- No JPA entities here. Each module lead writes their own entities against this schema.
- **Done when:** app starts on an empty DB, Flyway applies everything, `ApplicationStartsTests` green; schema
  reviewed by at least one other lead.

## B-5 `common` module · suggested: Krischan

- `Money` (BigDecimal-based, scale handling, arithmetic, rounding per R-12/R-14 only at output), JPA
  mapping (embeddable or `AttributeConverter`) to `NUMERIC(14,2)`.
- `DateRange` (inclusive start, inclusive/open end, overlap, days count, split by month/year: needed by
  engine and ledger pro-rata R-10).
- IBAN validation (check digit) + `IbanEncryptionConverter` (AES-256-GCM, key from env var), masking helper.
- `BusinessException` + global `@ControllerAdvice`; optimistic-lock handler with German message (F-85).
- `common.security.Role` {ADMIN, CLERK, MANAGEMENT}.
- Ports: `period.SettlementLock`, `parameter.SystemParameters`, `text.TextBlocks`; record `audit.AuditEvent`.
  Interfaces + Javadoc only (implementations come in settlement/admin). Provide a no-op default
  implementation for tests where useful.
- Thorough unit tests (this is used everywhere).
- **Done when:** merged with ≥ 90 % coverage of `common`; Javadoc on all public types.

## B-6 Security, layout & navigation · suggested: Rawand (security) + Lukas (layout)

- Spring Security: form login (`templates/admin/login.html`), BCrypt, CSRF, roles from `common.security.Role`,
  session timeout 30 min, lock after 5 failed attempts (F-80 basics), initial admin user from env var.
- Layout per the **binding UI mockups** (spec 3.5): [figure 7](../spec/figures/fig-07-p34.png) dashboard,
  [figure 8](../spec/figures/fig-08-p35.png) ledger, [figure 9](../spec/figures/fig-09-p36.png) lease wizard: header with property selector, search,
  alerts and user menu; left sidebar grouped (Übersicht, Stammdaten, Vermietung, Betriebskosten, Auswertung).
- Thymeleaf base layout `templates/layout/main.html` (Bootstrap 5.3), German UI, navigation with an entry
  for **every** module URL (`/dashboard`, `/properties`, `/persons`, `/leases`, `/ledger`, `/costs`,
  `/settlements`, `/reports`, `/admin`), shown per role. Each entry points to a placeholder page owned by
  the module (`templates/<module>/index.html`), so nobody has to edit the layout later.
- Error pages (403, 404, 500) in German.
- **Done when:** log in as each role, see the correct navigation, forbidden URLs return 403; integration
  test for login and role access.

---

## After bootstrap

Feature issues per module (from the F-ID tables in [modules.md](../architecture/modules.md)) are created
with `/create-issues` and claimed per [workflow.md](workflow.md). Suggested order inside R1, following
the data flow:
masterdata (F-01, F-02, F-04) → lease (F-10, F-11, F-16, F-03) → ledger (F-20 … F-23) and costs
(F-30 … F-37) in parallel → settlement engine (F-42) with reference tests early, using test fixtures
instead of waiting for the UI → settlement workflow (F-40, F-41, F-43 … F-47) → reporting → admin rest.
