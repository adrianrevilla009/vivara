# Phase 0: Foundations

Exit gate: `task doctor` passes and a first pull request merges through the
pipeline.

- [x] Public repository with the MIT licence
- [x] Name check against trademarks (see Known problems in `state.md`)
- [x] Pull-request pipeline with one required check, `pr-check`
- [ ] Branch protection on `main` (owner action, GitHub UI)
- [x] Pinned tool versions in `tools/versions.env`
- [x] Taskfile with `gate`, `lint`, `test`, `secrets`, `commit:check`
- [ ] `task doctor` with tests
- [ ] Git hooks with lefthook (pre-commit, commit-msg, pre-push)
- [x] `CLAUDE.md`, `state.md`, phase checklist
- [x] ADR template and first ADRs
- [x] Step-brief template
- [x] PR template and CODEOWNERS
- [ ] Claude Code settings, hooks, slash commands, reviewer agents
- [ ] Phase-exit review and learning note
