---
description: Implement the current step brief through to a merged pull request
---
Follow the loop in `CLAUDE.md` for the step in progress ($ARGUMENTS if given):
1. Branch from `main`: `<type>/<short-name>`.
2. Contracts first (`contracts/`), then failing tests for each acceptance criterion.
3. Implement the smallest change that passes, respecting the hexagonal layers.
4. Run `/gate`. Commit with a Conventional Commit and push.
5. Open a PR from `.github/pull_request_template.md`; wait for `pr-check`.
6. Run the reviewer agents that apply (architecture, security, tests,
   infrastructure, documentation) and address every finding.
7. Squash merge when green, then update `state.md`, `CHANGELOG.md`, ADRs and
   the learning note.
