#!/usr/bin/env bash
# Checks Flyway migrations: naming scheme, unique versions, merged files unchanged.
#   scripts/check-migrations.sh            (compares against origin/main)
#   BASE_REF=HEAD~1 scripts/check-migrations.sh
set -euo pipefail

DIR="src/main/resources/db/migration"
MODULES="common|masterdata|lease|ledger|costs|settlement|reporting|document|admin"
NAME_RE="^V[0-9]{4}_[0-9]{2}_[0-9]{2}_[0-9]{6}__(${MODULES})_[a-z0-9]+(_[a-z0-9]+)*\.sql$"
BASE_REF="${BASE_REF:-origin/main}"

cd "$(git rev-parse --show-toplevel)"
fail=0

if [ ! -d "$DIR" ]; then
  echo "No migrations yet ($DIR missing). OK."
  exit 0
fi

# 1. Naming
for f in "$DIR"/*; do
  [ -e "$f" ] || continue
  name="$(basename "$f")"
  if ! [[ "$name" =~ $NAME_RE ]]; then
    echo "ERROR: bad migration name: $name"
    echo "       expected V<yyyy>_<MM>_<dd>_<HHmmss>__<module>_<description>.sql (use scripts/new-migration.sh)"
    fail=1
  fi
done

# 2. Unique versions
dups="$(ls "$DIR" | grep -E '^V' | sed -E 's/__.*//' | sort | uniq -d || true)"
if [ -n "$dups" ]; then
  echo "ERROR: duplicate migration versions: $dups (recreate your unmerged file with scripts/new-migration.sh)"
  fail=1
fi

# 3. Immutability of migrations that exist on the base
if git rev-parse --verify --quiet "$BASE_REF" >/dev/null; then
  changed="$(git diff --name-status "$BASE_REF"...HEAD -- "$DIR" | grep -E '^(M|D|R)' || true)"
  if [ -n "$changed" ]; then
    echo "ERROR: merged migrations must never be modified, renamed or deleted:"
    echo "$changed"
    fail=1
  fi

  # 4. Ordering hint (warning only): new files older than the newest migration on the base
  newest_base="$(git ls-tree --name-only "$BASE_REF" "$DIR/" 2>/dev/null | xargs -r -n1 basename | grep -E '^V' | sort | tail -n1 || true)"
  if [ -n "$newest_base" ]; then
    for f in $(git diff --name-only --diff-filter=A "$BASE_REF"...HEAD -- "$DIR"); do
      n="$(basename "$f")"
      if [[ "$n" < "$newest_base" ]]; then
        echo "WARNING: $n is older than $newest_base on $BASE_REF."
        echo "         Consider recreating it with scripts/new-migration.sh so production never needs out-of-order."
      fi
    done
  fi
else
  echo "Note: base ref '$BASE_REF' not found; skipping immutability check."
fi

if [ "$fail" -ne 0 ]; then exit 1; fi
echo "Migrations OK."
