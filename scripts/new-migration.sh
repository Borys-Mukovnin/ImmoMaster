#!/usr/bin/env bash
# Creates a new, uniquely named Flyway migration for a module.
#   scripts/new-migration.sh <module> <description_in_snake_case>
# Example: scripts/new-migration.sh lease add_deposit_note
#   -> src/main/resources/db/migration/V2026_12_01_143005__lease_add_deposit_note.sql
set -euo pipefail

MODULES="common masterdata lease ledger costs settlement reporting document admin"
DIR="src/main/resources/db/migration"

cd "$(git rev-parse --show-toplevel)"

if [ $# -ne 2 ]; then
  echo "Usage: $0 <module> <description_in_snake_case>" >&2
  echo "Modules: $MODULES" >&2
  exit 1
fi
module="$1"
desc="$2"

if ! [[ " $MODULES " == *" $module "* ]]; then
  echo "Unknown module '$module'. Valid: $MODULES" >&2
  exit 1
fi
if ! [[ "$desc" =~ ^[a-z0-9]+(_[a-z0-9]+)*$ ]]; then
  echo "Description must be lower snake_case (a-z, 0-9, _): '$desc'" >&2
  exit 1
fi

mkdir -p "$DIR"
while :; do
  version="$(date +%Y_%m_%d_%H%M%S)"
  if ! ls "$DIR"/V"${version}"__*.sql >/dev/null 2>&1; then break; fi
  sleep 1
done

file="$DIR/V${version}__${module}_${desc}.sql"
cat > "$file" <<EOF
-- Module: ${module}
-- ${desc//_/ }
-- Forward-only. Never edit this file after it is merged to main; add a new migration instead.

EOF
echo "$file"
