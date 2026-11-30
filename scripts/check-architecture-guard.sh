#!/usr/bin/env bash
# Architecture guard: detects typical signatures of FOUNDATIONAL (tier-3) changes and requires the PR
# description to reference an Architecture Change Proposal accepted on the base branch.
# Pure additions (new deps, new files, new API) pass. Process: docs/architecture/decisions/README.md
#
#   PR_BODY="$(gh pr view 42 --json body -q .body)" BASE_REF=origin/main scripts/check-architecture-guard.sh
set -euo pipefail

BASE_REF="${BASE_REF:-origin/main}"
# Strip HTML comments: the PR template contains example "Proposal:" lines inside <!-- -->.
PR_BODY="$(printf '%s' "${PR_BODY:-}" | perl -0pe 's/<!--.*?-->//gs')"
MODULES="common masterdata lease ledger costs settlement reporting document admin"
ACP_DIR="docs/architecture/decisions/"

# Files whose MODIFICATION or DELETION is foundational (additions are fine).
# Keep in sync with docs/architecture/decisions/README.md §3.
FOUNDATION_RE='^(.*/package-info\.java|.*/ModularityTests\.java|src/main/java/de/immomaster/[^/]+\.java|docs/architecture/overview\.md|docs/architecture/decisions/.*\.md|\.github/workflows/.*|scripts/check-[^/]+\.sh)$'

cd "$(git rev-parse --show-toplevel)"

if ! git rev-parse --verify --quiet "$BASE_REF" >/dev/null; then
  echo "Note: base ref '$BASE_REF' not found; skipping architecture guard."
  exit 0
fi

findings=()
only_acp=true
has_changes=false

while IFS=$'\t' read -r status p1 p2; do
  [ -n "${status:-}" ] || continue
  has_changes=true
  # Renames: old path counts as modified/removed, new path as added
  case "$status" in
    R*) old="$p1"; new="$p2"; st="M" ;;
    *)  old="$p1"; new="$p1"; st="${status:0:1}" ;;
  esac
  for p in "$old" "$new"; do [[ "$p" == "$ACP_DIR"* ]] || only_acp=false; done

  # New top-level package = new module
  if [[ "$new" =~ ^src/(main|test)/java/de/immomaster/([^/]+)/ ]]; then
    pkg="${BASH_REMATCH[2]}"
    [[ " $MODULES " == *" $pkg "* ]] || findings+=("$new: new top-level package '$pkg' (= new module)")
  fi

  if [[ "$st" == "M" || "$st" == "D" ]]; then
    if [[ "$old" =~ $FOUNDATION_RE ]]; then
      findings+=("$old: foundational file $( [ "$st" = D ] && echo deleted || echo changed)")
    fi
    if [[ "$old" == "pom.xml" ]]; then
      if [ "$st" = "D" ] || git diff -U0 "$BASE_REF"...HEAD -- pom.xml | grep -E '^-' | grep -vqE '^---'; then
        findings+=("pom.xml: existing lines changed/removed (framework, version, plugin or quality-gate change)")
      fi
    fi
  fi
done < <(git diff --name-status "$BASE_REF"...HEAD)

if ! $has_changes; then echo "Architecture guard: no changes. OK."; exit 0; fi

if $only_acp; then
  echo "Architecture guard: proposal-only PR (changes only in $ACP_DIR)."
  echo "The architecture owner reviews and decides (CODEOWNERS). OK."
  exit 0
fi

if [ ${#findings[@]} -eq 0 ]; then
  echo "Architecture guard: no foundational changes detected. OK."
  exit 0
fi

echo "Possible foundational (tier-3) changes:"
printf '  - %s\n' "${findings[@]}"

ok=false
while IFS= read -r line; do
  value="$(echo "$line" | sed -E 's/^[[:space:]>*-]*[Pp]roposal:[[:space:]]*//; s/[`*]//g; s/[[:space:]]+$//')"
  [ -n "$value" ] || continue
  if [[ "$value" =~ ^([Nn]ot-needed|[Pp]re-approved) ]]; then
    echo "Declared: $value. The architecture owner must confirm this in review."
    ok=true
    continue
  fi
  path="$(echo "$value" | grep -oE 'docs/architecture/decisions/[A-Za-z0-9._-]+\.md' | head -n1 || true)"
  if [ -z "$path" ]; then
    echo "ERROR: cannot parse proposal reference: '$value'"
    continue
  fi
  if ! content="$(git show "$BASE_REF:$path" 2>/dev/null)"; then
    echo "ERROR: $path does not exist on $BASE_REF. The proposal must be accepted and merged first."
    continue
  fi
  if echo "$content" | grep -qiE '^\s*-?\s*\*\*Status:\*\*\s*accepted\b'; then
    echo "Referenced proposal is accepted on $BASE_REF: $path"
    ok=true
  else
    echo "ERROR: $path is not accepted on $BASE_REF ($(echo "$content" | grep -iE '\*\*Status:\*\*' | head -n1))."
  fi
done < <(printf '%s\n' "$PR_BODY" | grep -iE '^[[:space:]>*-]*proposal:' || true)

if $ok; then echo "Architecture guard: OK."; exit 0; fi

cat <<'EOF'

Architecture guard FAILED: this PR modifies foundations other code relies on.
Add ONE line to the PR description:
  Proposal: docs/architecture/decisions/<file>.md   (an ACP with Status: accepted on main)
  Proposal: not-needed (<reason>)                   (false positive, e.g. patch version bump; owner confirms)
No accepted proposal yet? Don't implement it: write one (docs/architecture/decisions/TEMPLATE.md,
Claude Code: /propose-change) and continue your task within the current architecture.
EOF
exit 1
