# Learning note: Phase 0, Foundations

## What was built

- A pull-request pipeline with one required check, `pr-check`, that runs
  `task gate`: shellcheck, actionlint, bats tests and gitleaks over the
  whole history, plus a Conventional Commits check on the PR title.
- `tools/versions.env`, the one place where tool versions are pinned, and
  `task doctor`, which checks a machine against it by profile.
- Git hooks with lefthook: lint and secret scan before a commit, message
  format on commit, the full gate before a push.
- The repository's memory for Claude Code: `CLAUDE.md`, `docs/plan/state.md`,
  phase checklists, step briefs, ADRs, and `.claude/` with guardrails,
  slash commands and reviewer agents.

## Concepts introduced

- **One entry point.** CI, the pre-push hook and Claude's Stop hook all call
  `task gate`, so local and remote checks cannot drift apart.
- **Pinning by SHA.** GitHub Actions are referenced by commit SHA, because a
  tag can be moved to different code; the tag stays in a comment.
- **Testing shell scripts.** bats tests run `doctor.sh` against fake tools on
  an isolated `PATH`, so results never depend on what the host has installed.
- **Defence in depth for an AI agent.** Settings deny rules match command
  prefixes; a PreToolUse hook adds pattern checks for chained commands.

## Try it locally (WSL2)

```bash
git clone https://github.com/adrianrevilla009/vivara && cd vivara
tools/scripts/install-tools.sh        # needs python3-venv, node 22, curl
export PATH="$HOME/.local/share/vivara-tools/bin:$PATH"
task doctor                           # cluster and IaC rows fail until phase 1 tools are installed
task hooks && task gate
```
