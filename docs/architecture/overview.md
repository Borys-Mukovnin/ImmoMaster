# Architecture overview & boundary rules

Spec basis: chapter 2.1 ([docs/spec/02.1-architektur-technologie-module.md](../spec/02.1-architektur-technologie-module.md)),
architecture figure: [docs/spec/figures/fig-01-p12.png](../spec/figures/fig-01-p12.png). This document turns the spec into **enforceable rules** for parallel work.

## 1. Shape

A **modular monolith** (spec 2.1.1): one Spring Boot app in one Docker container, three layers
(presentation: Thymeleaf; application: services; persistence: JPA/PostgreSQL), split into **modules = Java
packages** below `de.immomaster`. Caddy terminates TLS in front of it. Generated PDFs live in a file volume.

```
Browser ──HTTPS──▶ Caddy ──▶ Spring Boot app (Thymeleaf, Security, modules) ──JPA──▶ PostgreSQL 17
                                        └──▶ PDF volume
```

Why modules matter for us: each module is a **unit of ownership** (one lead, see
[modules.md](modules.md)). With hard boundaries between modules, 4 people and their agents can work in parallel without
stepping on each other. Spring Modulith **verifies** the boundaries in a test (`ModularityTests`) that runs
in CI.

## 2. Allowed dependencies between modules

Dependencies only point **downward** through these layers (no cycles):

```
Layer 4   reporting      admin
Layer 3   settlement
Layer 2   ledger         costs
Layer 1   lease
Layer 0   masterdata     document
Base      common         (shared kernel, depends on nothing; everyone may use it)
```

The table is the exact rule: a module may use the public API of the listed modules only.
**Everything not listed is forbidden.**

| Module | May depend on |
|---|---|
| `common` | – |
| `document` | `common` |
| `masterdata` | `common` |
| `lease` | `common`, `masterdata` |
| `ledger` | `common`, `masterdata`, `lease` |
| `costs` | `common`, `masterdata`, `lease` |
| `settlement` | `common`, `masterdata`, `lease`, `ledger`, `costs`, `document` |
| `reporting` | `common`, `masterdata`, `lease`, `ledger`, `costs`, `settlement` |
| `admin` | `common`, `masterdata`, `lease`, `ledger`, `settlement` |

This table is encoded in each module's `package-info.java` as
`@ApplicationModule(allowedDependencies = {...})`. Changing it requires an accepted **Architecture Change Proposal**
([process](decisions/README.md)), approved by the architecture owner.

## 3. How modules talk to each other

There are exactly three mechanisms, and which one to use depends on the direction:

| Situation | Mechanism | Example |
|---|---|---|
| A **higher** module needs data/actions from a **lower** one | Call the lower module's **public service** (synchronous) | `settlement` calls `ledger.LedgerService.bookSettlementResult(...)` (F-25) and `ledger.LedgerService.prepaymentsFor(...)` (F-43) |
| A **lower** module must **notify** higher ones that something happened | Publish a **domain event** (record in the publisher's top-level package); higher modules listen with `@ApplicationModuleListener` | `costs` publishes `CostDataChangedEvent(propertyId, year)` → `settlement` resets the period from CALCULATED to OPEN (2.3.3) |
| A **lower** module needs an **answer** from a higher one | A **port interface in `common`**, implemented by the higher module (dependency inversion) | `lease`/`costs`/`ledger` ask `common.period.SettlementLock.isLocked(propertyId, date)`, which `settlement` implements (F-46) |

Ports defined in `common` (created in bootstrap B-5; adding one = `shared:` PR):

| Port (in `common`) | Implemented by | Used by | Purpose |
|---|---|---|---|
| `period.SettlementLock` | settlement | lease, ledger, costs | Reject changes inside a released period (F-46) |
| `parameter.SystemParameters` | admin | ledger, costs, reporting, settlement | Typed system parameters (F-84): allocation order, alert thresholds, CO2 tier table … |
| `text.TextBlocks` | admin | settlement, document | Text blocks for letters (F-84) |
| `audit.AuditEvent` (record, published as event) | admin listens | everyone | Audit log entries beyond Envers (F-81): logins, releases, exports, deletions |

Rules:
- **Public API = top-level package of a module** (`de.immomaster.lease.*`): service interfaces/classes,
  `record` DTOs, `*Event` records, exceptions. Keep it small and return DTOs, never entities.
- Sub-packages (`internal`, `web`, `engine`, …) are **private** to the module. Spring Modulith fails the build
  if another module uses them.
- **No JPA associations across modules.** Store the foreign ID (`Long leaseId`). A DB foreign key constraint
  across modules **is** allowed and encouraged (data integrity), declared in the owning module's migration.
- **No cross-module repository access, no shared entities, no cross-module SQL joins in code.** Exception:
  `reporting` may use read-only queries (JPQL/native) across tables for dashboards/reports, marked
  `@Transactional(readOnly = true)` and kept in `reporting.internal.query`.
- Events are processed **after commit** (`@ApplicationModuleListener` = async + transactional). If you need
  the reaction in the same transaction, it is not an event. Use a direct call in the allowed direction.

## 4. Inside a module

```
de.immomaster.lease/
├── package-info.java          @ApplicationModule(displayName = "Lease", allowedDependencies = {...})
├── LeaseService.java          public API (interface or class), Javadoc on every method
├── LeaseSummary.java          public record DTO
├── LeaseChangedEvent.java     public event record
├── OccupancyConflictException.java
├── internal/                  entities, repositories, service implementations, schedulers
└── web/                       @Controller classes, form-backing objects, view models
templates/lease/               Thymeleaf views of this module (German UI text)
db/migration/V..__lease_*.sql  this module's schema changes
src/test/java/de/immomaster/lease/   tests mirror the package
```

- Controllers live in `web`, call only their **own module's** services, and return view names under
  `templates/<module>/`. A page needing data from a lower module gets it through the own service, which
  calls the lower module's API.
- URL prefix per module, so routes never collide: `/properties`, `/units`, `/persons` (masterdata) ·
  `/leases` (lease) · `/ledger` · `/costs` · `/settlements` · `/reports`, `/dashboard` · `/documents` ·
  `/admin`.
- Module-specific configuration: `src/main/resources/config/<module>.yml` (imported by `application.yml`
  via `spring.config.import`), with keys under `immomaster.<module>.*`. **Don't edit `application.yml`
  for module settings.**

## 5. Persistence rules

- **Each module owns its tables** (list in [modules.md](modules.md)). Only that module's migrations create
  or alter them.
- Migration file name: `V<yyyy>_<MM>_<dd>_<HHmmss>__<module>_<description>.sql`, generated by
  `scripts/new-migration.sh`. Timestamps instead of sequential numbers mean parallel branches never
  collide ([decision](decisions/2026-11-30-flyway-timestamp-migrations.md)). Merged migrations are
  immutable, so fix mistakes with a new migration.
- Dev profile sets `spring.flyway.out-of-order=true` (branches merge in any order). Production keeps it off.
  If your local DB gets confused: `docker compose down -v && docker compose up -d db`.
- IDs: `BIGINT GENERATED ALWAYS AS IDENTITY` (`Long` in Java). Business keys (unit code, lease number,
  person number) are separate unique columns. CSV import (S-04) uses business keys, never DB IDs.
- Money: `NUMERIC(14,2)`; intermediate engine values `NUMERIC(24,10)`; Java `Money`/`BigDecimal` only.
- Dates: `DATE` / `LocalDate`, ranges as `DateRange` in Java (`daterange` + exclusion constraints in
  PostgreSQL where the spec demands it, e.g. occupancy).
- `@Version` column `version BIGINT` on every aggregate root (optimistic locking, F-85).
- Envers `@Audited` on person, lease and all financial entities (F-81). Audit tables `*_aud` + `revinfo`.
- IBAN stored **encrypted** (AES-256-GCM via JPA `AttributeConverter` in `common`, key from env var, never
  in the DB or Git). Displayed masked for role MANAGEMENT (3.3.1).

## 6. Presentation rules

- Thymeleaf + Bootstrap 5.3. The shared layout (`templates/layout/`) and global CSS are **hotspots**.
  Bootstrap B-6 creates the navigation with an entry for **every** module up front, so nobody needs to
  edit the layout to add their module.
- German UI text directly in templates; validation messages directly in annotations
  (`@NotBlank(message = "Bitte Bezeichnung angeben")`). No shared message bundle.
- Authorization is checked **server-side** with `@PreAuthorize` on service or controller methods, using
  `common.security.Role`. Hide forbidden actions in the UI (`sec:authorize`), but never rely on hiding.
- PDFs: Thymeleaf HTML template → OpenHTMLtoPDF, via `document.PdfRenderer`. The letter *content* belongs
  to the requesting module (e.g. `templates/settlement/pdf/letter.html`).

## 7. Quality gates (CI, `./mvnw verify`)

| Gate | Tool | Threshold |
|---|---|---|
| Formatting | Spotless + google-java-format | must be clean (`./mvnw spotless:apply` fixes it) |
| Module boundaries | Spring Modulith `ApplicationModules.verify()` | no violations, no cycles |
| Tests | JUnit 5, Testcontainers (real PostgreSQL 17) | all green |
| Coverage | JaCoCo | `de.immomaster.settlement.engine` ≥ 90 % lines, overall ≥ 60 % (spec 3.8) |
| Migrations | `scripts/check-migrations.sh` | naming, no duplicate versions, merged files unchanged |
| Reference values | tests in `settlement` with `src/test/resources/reference-2025/` | deviation ≤ 0.01 € per party, ≤ 0.001 € per control total (spec 3.8) |
