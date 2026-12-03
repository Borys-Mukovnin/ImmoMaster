---
name: start
description: Session start / onboarding. Identifies the team member, checks their environment, gathers project state from GitHub (phase, red main, reviews waiting, own in-progress work and handoffs, decisions, available issues by priority across all modules) and recommends the next action. Use when the user opens a session without a concrete task, e.g. "hi", "start", "what should I do", "what am I responsible for", "what's next".
---

# Start session

Follow `docs/process/onboarding.md` §2 exactly:

1. **Identify** the user via `gh api user -q .login` and the team roster in `docs/architecture/modules.md`
   (ask if not found; if `gh` isn't authenticated, guide through onboarding §1).
2. **Environment check**: only report problems (gh auth, Java 21, Docker running, Git Bash on Windows,
   uncommitted changes on `main`).
3. **Gather state** with the `gh`/`git` commands in §2.3 (run independent commands in parallel). Detect the
   phase (no `pom.xml` on `origin/main` = bootstrap) and read handoff comments on the user's open issues.
4. **Prioritize** per §2.4.
5. **Brief** the user in the compact format of §2.5 (in their language), then recommend **one** next step
   and ask for confirmation (once; then keep going per §2.5).

Do not claim issues, create branches or change files in this skill. Only act after the user confirms,
by switching to the matching skill (`implement-issue`, `create-issues`, `review-proposals`, …).
