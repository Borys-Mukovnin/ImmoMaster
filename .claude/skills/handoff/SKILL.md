---
name: handoff
description: Stop work on the current issue cleanly so another session/agent/person can continue: commit WIP, push, ensure a draft PR, post a structured handoff comment on the issue. Use when the session ends, context is nearly full, or the user switches tasks.
---

# Handoff

Rules: `docs/process/coordination.md` §7.

1. Determine the issue number from the branch name (`<type>/<issue>-…`) or ask.
2. `git add -A && git commit -m "wip(<module>): <short state>"` (skip if clean). Don't commit secrets/.env.
3. `git push -u origin HEAD` (or `--force-with-lease` if rebased).
4. Ensure a draft PR exists: `gh pr view --json number,url,isDraft`, or create it with
   `gh pr create --draft --fill` (body: `Closes #<issue>` + "WIP, see handoff on issue").
5. Run `./mvnw verify` (or note why not) to report the true state.
6. Post the handoff comment with `gh issue comment <issue> --body-file <tmpfile>`:

```markdown
## Handoff: <YYYY-MM-DD HH:mm>, <human>/<agent>
**Branch / PR:** <branch> · #<pr> (draft)
**Done:**
- …
**Next steps (in order):**
1. …
**Open questions / blockers:**
- …
**Gotchas:**
- …
**Verify state:** `./mvnw verify` → <green | failing in X because Y>
```

7. Ask the user whether they continue later (stay assigned) or release the issue
   (`gh issue edit <n> --remove-assignee @me --add-label status:ready --remove-label status:in-progress`).
