@AGENTS.md

# Claude Code specifics

Everything in AGENTS.md applies. The additions below only make the same workflow faster in Claude Code.

## Skills (in `.claude/skills/`)

| Skill | Use it to |
|---|---|
| `/start` | Session start: who am I, what's waiting, which issue is next (run it for open-ended first messages) |
| `/implement-issue <nr>` | Do the full lifecycle for one issue: claim, branch, spec lookup, implement, test, PR |
| `/new-migration <module> <description>` | Create a correctly named Flyway migration |
| `/sync-branch` | Rebase on `main` and resolve conflicts by the team rules |
| `/handoff` | Stop mid-task cleanly: push, draft PR, handoff comment |
| `/create-issues <F-IDs or topic>` | Turn spec requirements into well-formed GitHub issues |
| `/propose-change <topic>` | Write an Architecture Change Proposal instead of implementing a major change |
| `/review-proposals [pr]` | Architecture owner only (user-invoked): review open proposals, record the owner's decision |

## Subagents (in `.claude/agents/`)

- `spec-checker`: compares your diff against the requirement IDs of the issue. Run it before opening a PR.
- `pr-reviewer`: reviews a diff against the hard rules (boundaries, money, migrations, tests).

## Parallel sessions

- One session = one issue at a time, each with its own branch and worktree. Start parallel sessions with
  `claude --worktree <issue-nr>-<slug>` (or `git worktree add ../immomaster-<nr> -b <branch>`).
- Never run two sessions on the same branch. Subagents inside a session may read/research in parallel,
  but only the main session commits.

## Tool notes

- Use `gh` for all GitHub actions (issues, PRs, comments). Never `git push --force` to `main`;
  use `--force-with-lease` only on your own branch.
- Personal preferences belong in `CLAUDE.local.md` or `.claude/settings.local.json` (both git-ignored),
  not in this file.
