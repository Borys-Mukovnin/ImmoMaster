# Onboarding & session start

How a team member gets going, and what **any agent does at the start of a session**. Claude Code runs the
whole routine via `/start`. Other agents: "Follow docs/process/onboarding.md §2".

## 1. First-time setup (once per person)

| Step | Command / action |
|---|---|
| Prerequisites | Git, **JDK 21** (Temurin), **Docker Desktop** (running), **GitHub CLI**, Node.js (only for re-splitting the spec), your agent (Claude Code recommended) |
| GitHub access | Accept the repo invitation, then `gh auth login` |
| Clone | `gh repo clone Borys-Mukovnin/ImmoMaster && cd ImmoMaster` |
| Git identity | `git config user.name "<Your Name>"` · `git config user.email "<your mail>"` |
| Windows | Use **Git Bash** for `./mvnw` and `scripts/*.sh` (or `mvnw.cmd`) |
| Start | Open your agent in the repo folder (`claude`) and type **`/start`** (other agents: "start the session per docs/process/onboarding.md") |

## 2. Session-start routine (for agents)

Run this when the user opens a session **without a concrete task** ("hi", "what should I do?", "start",
"what am I responsible for?"). If they give a concrete task, skip to that task (but still respect §2.3's
blockers, like a red `main`).

### 2.1 Identify the user
1. `gh api user -q .login` (if this fails: `gh auth login` is missing, so guide through §1).
2. Match the login against the **team roster** in `docs/architecture/modules.md`. Not found → ask which team
   member they are (Borys, Krischan, Rawand, Lukas) and continue with that. Don't ask them to do anything
   about the roster; Borys maintains it.
3. From the roster: their modules (lead of), focus, suggested bootstrap tasks, and whether they are the
   architecture owner.

### 2.2 Quick environment check (only report problems)
- `git remote -v` points to GitHub; `git fetch origin` works.
- `java -version` is 21; `docker info` succeeds (needed for tests). On Windows: running in Git Bash?
- Current branch: on `main` with uncommitted changes? Warn. On a feature branch? Note which issue it belongs to.
- Never install anything or change global config without asking.

### 2.3 Gather the state (GitHub is the source of truth)
```bash
git fetch origin
git ls-tree --name-only origin/main pom.xml                     # missing → BOOTSTRAP phase
gh run list --branch main --limit 3 --json workflowName,conclusion,displayTitle   # is main red?
gh issue list --assignee @me --state open --json number,title,labels             # my claimed issues
gh pr list --author @me --json number,title,isDraft,reviewDecision,headRefName    # my PRs
gh pr list --search "review-requested:@me" --json number,title,author             # waiting for my review
gh issue list --label needs:decision --state open --json number,title,labels      # open questions
gh issue list --label status:ready --state open --json number,title,labels,body   # ready work
gh pr list --label type:proposal --json number,title,author                       # proposals (owner)
```
Also look for **handoff comments** on the user's in-progress issues (`gh issue view <n> --comments`).

### 2.4 Prioritize (first match wins)
1. **`main` is red** and the user's PR caused it → fix or revert now. (Someone else's → tell the user who.)
2. **A teammate asked the user for a review** → do it first. Offer the `pr-reviewer` subagent as a
   pre-review. Reviews are optional: automatic CODEOWNERS requests don't block anyone, so only mention them.
3. **Own in-progress work / handoffs** → continue it (`/implement-issue <n>` picks up the handoff).
4. **Own PRs with requested changes or failing CI** → fix.
5. **`needs:decision` in the user's modules** (or proposals, if architecture owner → `/review-proposals`).
6. **Next ready issue**:
   - *Bootstrap phase:* the user's suggested B-task if unclaimed and unblocked; otherwise any unclaimed B-task.
     B-1 blocks all others.
   - *Feature phase:* the available issue with the highest priority **across all modules**, whoever leads the module
     or is nominally assigned ([workflow.md](workflow.md#which-issue-next)).
   - Nothing available → suggest `/create-issues` for R1 requirements without an issue, reference tests or reviews.

### 2.5 Brief the user, then propose one action
Present compactly, in the user's language (German or English):

```
👋 <Name> · lead of <modules> · phase: <bootstrap | features>, R1 implementation until 07.12.
⚠ Attention:  <red main / reviews waiting / decisions needed>   (omit if none)
▶ Continue:   #<n> <title> (handoff from <date>)                 (omit if none)
📋 Next up:   #<n> <title> · #<n> <title> · #<n> <title>
Commands:     /implement-issue <n> · /sync-branch · /handoff · /create-issues <module> · /propose-change
```

Then recommend **one** concrete next step and ask for confirmation ("Shall I start `/implement-issue 12`?").
**Never claim an issue or change anything without the user's confirmation.** One confirmation is enough: after that,
keep taking the next available issue ([workflow.md](workflow.md#which-issue-next)) until the user stops you. If the
user already said to work on the open issues, don't ask at all.

## 3. Command cheat sheet

| I want to… | Claude Code | Any other agent (prompt) |
|---|---|---|
| See what to do | `/start` | "Start the session per docs/process/onboarding.md §2" |
| Work on an issue | `/implement-issue 42` | "Implement issue #42 following docs/process/workflow.md" |
| Update my branch | `/sync-branch` | "Rebase on origin/main per docs/process/coordination.md §8" |
| Stop for today | `/handoff` | "Do a handoff per docs/process/coordination.md §7" |
| Fill my backlog | `/create-issues lease` | "Create issues for module lease per .claude/skills/create-issues/SKILL.md" |
| DB change | `/new-migration lease add_x` | "Run scripts/new-migration.sh lease add_x" |
| Suggest a big change | `/propose-change <topic>` | "Write an ACP per docs/architecture/decisions/README.md" |
| Review proposals (owner) | `/review-proposals` | – |
| Pre-review a PR | "use the pr-reviewer subagent on PR 57" | "Review PR 57 per .claude/agents/pr-reviewer.md" |

## 4. Parallel sessions (optional)

One person can run several agents at once, each on its own issue in its own worktree:
`claude --worktree <issue>-<slug>` (or `git worktree add ../immomaster-<n> -b <branch> origin/main`). Details:
[coordination.md §9](coordination.md#9-parallel-sessions-on-one-machine).
