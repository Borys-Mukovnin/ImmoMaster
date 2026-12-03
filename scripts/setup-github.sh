#!/usr/bin/env bash
# One-time GitHub setup for the repo: labels, merge settings, branch protection, optional bootstrap issues.
#   scripts/setup-github.sh                       labels + settings + protection
#   scripts/setup-github.sh --bootstrap-issues    additionally create issues B-1 … B-6
# Requires: gh (authenticated, admin on the repo). Safe to re-run (labels are upserted).
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"
REPO="$(gh repo view --json nameWithOwner -q .nameWithOwner)"
echo "Repository: $REPO"

label() { gh label create "$1" --color "$2" --description "$3" --force --repo "$REPO" >/dev/null && echo "  label $1"; }

echo "Labels…"
label "status:ready"        "0e8a16" "Ready to be claimed"
label "status:in-progress"  "fbca04" "Claimed; someone is working on it"
label "status:blocked"      "b60205" "Waiting for another issue or decision"
label "status:review"       "1d76db" "PR open and ready for review"
for m in common masterdata lease ledger costs settlement reporting document admin infra; do
  label "module:$m" "c5def5" "Module $m"
done
label "type:feature"     "a2eeef" "New functionality from the spec"
label "type:bug"         "d73a4a" "Behaviour differs from the spec"
label "type:shared"      "5319e7" "Hotspot change (common, build, config, layout, rules)"
label "type:api-request" "d4c5f9" "Request for another module's public API"
label "type:chore"       "ededed" "Tooling, build, maintenance"
label "type:docs"        "0075ca" "Documentation"
label "type:proposal"    "8b0000" "Architecture Change Proposal: needs architecture owner's decision"
label "release:R1"       "006b75" "Release 1 (acceptance 11.12.2026)"
label "release:R2"       "bfdadc" "Release 2 (after project end)"
label "needs:decision"   "e99695" "Spec/architecture question must be decided"
label "needs:human"      "ff7619" "Agent is stuck and needs a human"

echo "Merge settings (squash only, delete branch on merge)…"
gh repo edit "$REPO" --enable-squash-merge --enable-merge-commit=false --enable-rebase-merge=false \
  --delete-branch-on-merge >/dev/null

echo "Branch protection on main…"
if ! gh api -X PUT "repos/$REPO/branches/main/protection" --input - >/dev/null <<'JSON'
{
  "required_status_checks": { "strict": true, "contexts": ["Build & verify", "Repo hygiene (migrations)", "Architecture guard"] },
  "enforce_admins": false,
  "required_pull_request_reviews": {
    "required_approving_review_count": 0,
    "require_code_owner_reviews": false,
    "dismiss_stale_reviews": false
  },
  "restrictions": null,
  "required_linear_history": true,
  "allow_force_pushes": false,
  "allow_deletions": false
}
JSON
then
  echo "  ! Could not set branch protection. Private repos on a free personal account need GitHub Pro"
  echo "    (free via GitHub Education / Student Developer Pack). Until then: team rule 'never push to main'."
fi

if [ "${1:-}" = "--bootstrap-issues" ]; then
  echo "Bootstrap issues…"
  mk() { # title, labels, anchor, blocked-by
    local body="Task description and acceptance criteria: [docs/process/bootstrap.md](https://github.com/$REPO/blob/main/docs/process/bootstrap.md#$3)"
    [ -n "${4:-}" ] && body="$body"$'\n\n'"Blocked by #$4"
    gh issue create --repo "$REPO" --title "$1" --label "$2" --body "$body" | sed -E 's#.*/##'
  }
  b1="$(mk "[infra] B-1 Maven project skeleton with Modulith, Spotless, JaCoCo" "module:infra,type:chore,release:R1,status:ready" "b-1-maven-project-skeleton-blocks-all--suggested-borys")"
  echo "  #$b1 B-1"
  for spec in \
    "[infra] B-2 Docker Compose, Dockerfile, Caddy, .env.example|module:infra|b-2-docker--local-environment--suggested-lukas" \
    "[infra] B-3 CI green, branch protection, CODEOWNERS|module:infra|b-3-ci-green--github-protection--suggested-borys" \
    "[infra] B-4 Baseline Flyway schema from ER model (2.3)|module:infra|b-4-baseline-schema-flyway-from-er-model--suggested-rawand" \
    "[common] B-5 common module: Money, DateRange, IBAN, errors, ports|module:common|b-5-common-module--suggested-krischan" \
    "[infra] B-6 Security, base layout and navigation|module:infra|b-6-security-layout--navigation--suggested-rawand-security--lukas-layout"; do
    IFS='|' read -r title mod anchor <<<"$spec"
    n="$(mk "$title" "$mod,type:chore,release:R1,status:blocked" "$anchor" "$b1")"
    echo "  #$n ${title}"
  done
fi

echo "Done."
