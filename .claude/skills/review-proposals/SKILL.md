---
name: review-proposals
description: For the architecture owner. List open Architecture Change Proposals, summarize and assess them, and record the owner's explicit decision (accept/reject) in the proposal file and PR.
disable-model-invocation: true
argument-hint: "[proposal PR number]"
---

# Review architecture change proposals

You assist the **architecture owner** (see `docs/architecture/decisions/README.md`). **You never decide.**
You change a status only after the user explicitly says "accept #N" or "reject #N" in this conversation.

## 1. Overview
`gh pr list --label type:proposal --state open --json number,title,author,createdAt,url`
If `$ARGUMENTS` names a PR, only handle that one.

## 2. For each proposal
1. `gh pr view <n> --json title,body,files,comments,reviews` and `gh pr diff <n>`. Read the proposal file.
2. Check it against: the spec (2.1.2 technology decisions, NF requirements), existing accepted/rejected ACPs
   in `docs/architecture/decisions/`, the module boundaries (`docs/architecture/overview.md`), the deadline
   (R1 implementation ends 07.12.2026, acceptance 11.12.2026), and team cost (who has to change what).
3. Present: **summary (3 lines)** · **strongest argument for** · **strongest argument against / risks** ·
   **spec conflict? (needs Änderungsantrag?)** · **missing information** · **your recommendation**.
4. Ask the user for the decision: accept / reject / request changes (with questions for the author).

## 3. Apply the user's decision (only when explicitly given)
- **Request changes:** `gh pr review <n> --request-changes --body "<questions>"`.
- **Accept / reject:**
  1. `gh pr checkout <n>`. Edit the proposal file: `Status: accepted` or `Status: rejected`;
     `Approved by: <owner name>, <date>` (for accepted); fill `Decision notes` with the user's reasoning and
     conditions.
  2. Commit `proposal: accept <slug>` / `proposal: reject <slug>` and push to the PR branch.
  3. Tell the user to approve and merge the PR **themselves** in GitHub, or ask whether you should run
     `gh pr review <n> --approve` + `gh pr merge <n> --squash --delete-branch` on their behalf now.
     Rejected proposals are merged too, as a record.
  4. For accepted proposals: offer to create implementation issues from its "Implementation plan"
     (labels `type:feature`/`type:chore`, body contains `Proposal: docs/architecture/decisions/<file>.md`).
