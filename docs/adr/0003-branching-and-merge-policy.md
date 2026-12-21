# ADR 0003: Branching and merge policy

- Status: accepted
- Date: 2026-12-21
- Deciders: Claude Code (approval delegated by the owner)

## Context

Claude Code works autonomously and uses the owner's GitHub account, so it
opens and merges pull requests as the owner. GitHub does not let a pull
request's author approve it.

## Decision

- Trunk-based: short-lived branches, one PR per step, ~400 changed lines.
- Squash merge only; the PR title becomes the commit, so CI checks the PR
  title against Conventional Commits.
- `main` is protected: the `pr-check` status check must pass on an
  up-to-date branch, linear history, no force pushes or deletions. Zero
  required approvals, because self-approval is impossible.
- In place of an approval, Claude runs its reviewer agents (architecture,
  security, tests, infrastructure, documentation) and addresses findings
  before merging. The owner reviews at each phase exit.

## Alternatives considered

- A second GitHub account or a GitHub App as approver: extra setup and
  credentials for little gain at this stage.
- Required approvals by the owner: would stall autonomous work for hours.

## Consequences

Quality rests on automated gates and reviewer agents between phase exits, so
gates must never be relaxed without the owner's approval. Branch protection
is set by the owner in the GitHub UI, since this session's token cannot
change repository settings.
