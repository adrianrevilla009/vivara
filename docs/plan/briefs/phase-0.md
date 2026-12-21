# Phase 0 step briefs

Phase 0 has no product code, so its briefs are short and kept in one file.

## Step 0.1: pull-request pipeline

Goal: every pull request runs the same gate as the laptop, and one required
check decides whether it can merge.
Acceptance criteria:
1. A PR title that is not a Conventional Commit fails `pr-check`.
2. `task gate` runs shellcheck, actionlint, bats tests and gitleaks, locally
   and in CI with the same commands.
3. Tool versions come from one file, `tools/versions.env`.
Tests: bats tests for the commit message check.
Risks and ADRs: ADR 0002 (tooling), ADR 0003 (merge policy).

## Step 0.2: `task doctor` and git hooks

Goal: one command tells a developer whether their machine is ready.
Acceptance criteria:
1. Doctor passes when tools match their pins, and fails with an install hint
   when a tool is missing, too old, on another major version or unreadable.
2. Profiles (`repo`, `build`, `cluster`, `iac`) can be checked separately.
3. Hooks: pre-commit lint and secret scan, commit-msg format, pre-push gate.
Tests: bats tests with fake tools on an isolated PATH.

## Step 0.3: operating manual, ADRs and templates

Goal: a new session can start from the repository alone.
Acceptance criteria:
1. `CLAUDE.md`, `state.md`, the phase checklist, step-brief and ADR
   templates exist.
2. ADRs record the decisions taken so far.
Tests: the gate's documentation check (added in phase 1) will require them.

## Step 0.4: Claude Code configuration

Goal: guardrails live in the repository, not in memory.
Acceptance criteria:
1. `.claude/settings.json` allows build and test commands and denies
   `terraform apply`/`destroy`, non-local `kubectl`, force pushes and reading
   secret files.
2. Slash commands `/plan-step`, `/implement-step`, `/gate`, `/adr`,
   `/phase-exit`, and reviewer agents for architecture, security, tests,
   infrastructure and documentation.
3. A test checks the deny list is present.
