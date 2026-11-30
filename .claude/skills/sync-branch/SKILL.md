---
name: sync-branch
description: Rebase the current feature branch onto origin/main and resolve conflicts following the team's ownership rules. Use after a shared PR was merged, before opening/updating a PR, or when the user says sync/rebase/update branch.
---

# Sync branch with main

Rules: `docs/process/coordination.md` §8.

1. `git status`: commit or stash uncommitted work first. Never run this on `main`.
2. `git fetch origin && git rebase origin/main`
3. For each conflict (`git diff --name-only --diff-filter=U`):
   - **Own module files** (`de/immomaster/<my-module>/`, `templates/<my-module>/`, own tests): merge both sides
     carefully, keeping main's changes and re-applying ours.
   - **Other modules / hotspots**: take main's version with `git checkout --ours <file>`. Careful: during a
     rebase `--ours` = main and `--theirs` = your commit (the reverse of a merge); check with `git diff`.
     Re-apply our change only if it was legitimate. It should normally live in a separate `shared:` PR.
   - **Migrations**: if our unmerged migration has the same version as one on main, recreate it with
     `bash scripts/new-migration.sh` and move the content. Never edit a migration that exists on main.
   - **Generated `docs/spec/*.md`**: take main's version.
   - Can't judge someone else's logic? `git rebase --abort`, comment on the issue with `needs:human`, stop.
4. `git add <files> && git rebase --continue` until done.
5. `./mvnw spotless:apply && ./mvnw verify`. A clean merge can still break semantically.
6. `git push --force-with-lease` (own branch only, never main).
7. Report which conflicts occurred and how they were resolved.
