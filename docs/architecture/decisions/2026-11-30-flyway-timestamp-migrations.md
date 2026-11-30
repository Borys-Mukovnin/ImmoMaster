# Timestamped, append-only Flyway migrations

- **Status:** accepted
- **Type:** architecture
- **Date:** 2026-11-30
- **Deciders:** team
- **Spec refs:** 2.1.2 (Flyway), 6.3 (installation via `docker compose up -d`)

## Context
With sequential versions (`V7__…`), two parallel branches both create `V7`. That is the most frequent
collision in multi-agent work. Edited migrations break every database that already ran them.

## Decision
- File name: `V<yyyy>_<MM>_<dd>_<HHmmss>__<module>_<description>.sql`
  (e.g. `V2026_12_01_143005__lease_add_deposit_note.sql`). Flyway reads the version as `2026.12.01.143005`.
  Always create files with `scripts/new-migration.sh <module> <description>`.
- One module per file; a module only touches its own tables (FK constraints to other modules' tables allowed).
- Migrations on `main` are **immutable**: never edit, rename or delete them; fix with a new migration.
- CI (`scripts/check-migrations.sh`) fails on bad names, duplicate versions, and changes to migrations that
  exist on `main`.
- Dev profile: `spring.flyway.out-of-order=true`. Production/CI: default (false). Fresh DB in CI every run.
- The **baseline schema** for all R1 tables is created once in bootstrap task B-4 from the ER model (2.3),
  one file per module, ordered so that referenced tables come first.

## Consequences
- No version collisions between branches. If two files get the same second, the later branch renames its
  (unmerged) file.
- Local DBs may need a reset after rebases: `docker compose down -v && docker compose up -d db`.
