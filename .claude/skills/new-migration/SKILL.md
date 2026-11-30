---
name: new-migration
description: Create a new Flyway migration file with the team's timestamp naming scheme for a given module. Use whenever a database schema change (table, column, constraint, index, seed data) is needed.
argument-hint: <module> <description_in_snake_case>
---

# New Flyway migration

Rules: `docs/architecture/decisions/2026-11-30-flyway-timestamp-migrations.md` and `docs/architecture/overview.md` §5.

1. Check that the change only touches tables **owned by the module** (see `docs/architecture/modules.md`).
   If not, stop: the owning module must make the change (open a `type:api-request` issue).
2. Create the file: `bash scripts/new-migration.sh $ARGUMENTS`. It prints the path. Never name files by hand
   and never reuse/edit an existing migration that is on `main`.
3. Write idempotence-free, forward-only SQL for PostgreSQL 17:
   - snake_case English names from `docs/glossary.md`
   - money `NUMERIC(14,2)`, ids `BIGINT GENERATED ALWAYS AS IDENTITY`, `version BIGINT NOT NULL DEFAULT 0`
   - constraints from the spec (UNIQUE/CHECK/FK/exclusion) with explicit names: `<table>_<cols>_uk`,
     `<table>_<rule>_ck`, `<table>_<ref>_fk`
   - Envers: add the matching `<table>_aud` table for `@Audited` entities
4. Run `bash scripts/check-migrations.sh` and `./mvnw verify` (Testcontainers applies all migrations).
5. If your local dev DB complains after rebases: `docker compose down -v && docker compose up -d db`.
