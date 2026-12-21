# ADR 0002: Repository tooling and pinned versions

- Status: accepted
- Date: 2026-12-21
- Deciders: Claude Code (approval delegated by the owner)

## Context

Gates must behave the same on the laptop (WSL2) and in GitHub Actions, and
tool upgrades must be deliberate. The repository must stay free to run.

## Decision

- **Task** (taskfile.dev) is the single entry point. CI calls `task gate`,
  the pre-push hook calls `task gate`, so both run identical checks.
- **`tools/versions.env`** holds every pinned version; doctor, installer and
  workflows read it. A version changes only there, in its own PR.
- **`tools/scripts/install-tools.sh`** installs repo tooling into one user
  directory, no sudo: shellcheck and actionlint from PyPI wheels
  (`shellcheck-py`, `actionlint-py`), Task, lefthook and bats from npm,
  gitleaks from its GitHub release with checksum verification.
- **lefthook** manages git hooks; **bats** tests our shell scripts;
  **gitleaks** scans for secrets; **shellcheck** and **actionlint** lint.
- **`task doctor`** checks tools by profile (`repo`, `build`, `cluster`,
  `iac`): installed and at least the pin; most tools must also share the
  pin's major version (git, Python and Docker only need the minimum). CI checks
  `repo,build`; cluster and IaC tools are checked on the laptop.
- GitHub Actions are pinned by commit SHA, with the tag in a comment.

## Alternatives considered

- Make: fine, but Taskfile is easier to read and cross-platform.
- asdf or mise for versions: another tool to install before anything works;
  may be adopted later if runtime pinning becomes painful.
- pre-commit (Python framework): heavier, and lefthook is in the plan.
- Downloading every binary from GitHub releases: needs per-tool checksum
  logic; package registries already pin and verify.

## Consequences

One file to update for upgrades (Renovate can manage it later). Installing
needs Python 3 and Node, which the project needs anyway.
