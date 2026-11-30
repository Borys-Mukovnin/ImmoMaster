#!/usr/bin/env bash
# Moves open issues from `status:blocked` to `status:ready` once every issue/PR referenced in their
# "Blocked by #N" line(s) is closed. Runs automatically via .github/workflows/auto-unblock.yml;
# can also be run locally (needs only an authenticated `gh`):
#
#   scripts/unblock-issues.sh             # apply
#   DRY_RUN=1 scripts/unblock-issues.sh   # only report
#
# Convention: write blockers in the issue body as "Blocked by #12" or "Blocked by #12, #15".
# Issues labelled status:blocked without such a line (e.g. waiting for a decision) are left alone.
set -euo pipefail

DRY_RUN="${DRY_RUN:-0}"
changed=0

mapfile -t blocked < <(gh issue list --state open --label "status:blocked" --limit 500 --json number --jq '.[].number')

if [ ${#blocked[@]} -eq 0 ]; then
  echo "No blocked issues."
  exit 0
fi

for num in "${blocked[@]}"; do
  [ -n "$num" ] || continue
  body="$(gh issue view "$num" --json body --jq '.body')"
  refs="$(printf '%s\n' "$body" | grep -iE 'blocked by' | grep -oE '#[0-9]+' | tr -d '#' | sort -un || true)"

  if [ -z "$refs" ]; then
    echo "#$num: no 'Blocked by #N' reference, left as is."
    continue
  fi

  still_open=()
  closed=()
  for ref in $refs; do
    # The issues endpoint also covers PRs (state "closed" once merged or closed).
    state="$(gh api "repos/{owner}/{repo}/issues/$ref" --jq '.state' 2>/dev/null || echo "unknown")"
    if [ "$state" = "closed" ]; then closed+=("#$ref"); else still_open+=("#$ref"); fi
  done

  if [ ${#still_open[@]} -gt 0 ]; then
    echo "#$num: still blocked by ${still_open[*]}"
    continue
  fi

  echo "#$num: all blockers closed (${closed[*]}), so it moves to status:ready"
  changed=$((changed + 1))
  if [ "$DRY_RUN" != "1" ]; then
    gh issue edit "$num" --remove-label "status:blocked" --add-label "status:ready" >/dev/null
    gh issue comment "$num" --body "Unblocked automatically: all blockers (${closed[*]}) are closed. This issue is now \`status:ready\` and can be claimed." >/dev/null
  fi
done

echo "Done. ${changed} issue(s) unblocked$( [ "$DRY_RUN" = "1" ] && echo " (dry run)")."
