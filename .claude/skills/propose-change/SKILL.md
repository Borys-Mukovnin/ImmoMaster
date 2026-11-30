---
name: propose-change
description: Write an Architecture Change Proposal (ACP) instead of implementing a foundational (tier-3) change, i.e. one that would force others to rewrite existing code or change how everyone builds the system. Examples are replacing/removing a framework, major upgrades, project-wide library conventions, module structure/dependency changes, changed cross-cutting conventions, breaking common APIs, weaker quality gates, spec technology deviations and cross-module refactors. Not needed for additive changes like a library used only inside one module.
argument-hint: <short topic>
---

# Propose an architecture change: $ARGUMENTS

Process and tiers: `docs/architecture/decisions/README.md` §1. First confirm it really is **tier 3**
(it forces others to change existing code or changes how everyone builds). If it's tier 1/2, no proposal
is needed: tell the user and proceed with the normal workflow. For tier 3: **do not implement the change.**
Only the architecture owner can accept it.

1. **Check history:** `grep -ril "<keywords>" docs/architecture/decisions/` and
   `gh pr list --label type:proposal --state all --search "<keywords>"`.
   - Already accepted → no proposal needed; reference it.
   - Already rejected or open → don't duplicate. Comment on the existing PR with new arguments, or only
     re-propose with substantially new evidence (state what changed).
2. **Check the spec:** technology decisions in `docs/spec/02.1-architektur-technologie-module.md` and NF
   requirements. If the proposal deviates from the Pflichtenheft, say so explicitly. It then also needs a
   formal change request (Änderungsantrag, spec 4.6.6).
3. **Gather evidence:** concrete code locations, the requirement that is hard to meet, measurements,
   documentation links, compatibility with Spring Boot 4 / Java 21, licence. Estimate effort and deadline impact
   honestly (R1 implementation ends 07.12.2026).
4. **Write the file:** copy `docs/architecture/decisions/TEMPLATE.md` to
   `docs/architecture/decisions/<today YYYY-MM-DD>-<slug>.md`, fill **every** section, `Status: proposed`.
   Include at least two alternatives, one of them "keep current approach".
5. **Open the proposal PR** with only that file:
   ```bash
   git fetch origin && git switch -c proposal/<slug> origin/main
   git add docs/architecture/decisions/<file>.md
   git commit -m "proposal: <summary>"
   git push -u origin proposal/<slug>
   gh pr create --title "proposal: <summary>" --label type:proposal --body "<2–4 line summary + link to file>"
   ```
   (Use a separate worktree if you're in the middle of another issue.)
6. **Link it** from the issue/PR that triggered it: `gh issue comment <nr> --body "Proposal opened: #<pr>"`.
7. **Continue the original task within the current architecture.** If it is truly blocked without the change,
   set `status:blocked` on that issue with "Blocked by #<proposal-pr>" and tell the user.
8. Report to the user: proposal PR link, one-paragraph summary, what you did meanwhile.
