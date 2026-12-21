# State

Updated: 2026-12-21

## Current phase

**Phase 1: Platform skeleton, block 1 (build and libraries).** Checklist:
[`phase-1.md`](phase-1.md). Phase 0 is complete (owner exit review pending).

## Step in progress

Step 1.3: `platform-errors` v0.

## Done

- Step 0.0: repository bootstrapped (MIT licence, README, editor settings).
- Step 0.1: pull-request pipeline, pinned tool versions, commit format check (#1).
- Step 0.2: `task doctor` with profiles and lefthook git hooks (#2).
- Step 0.3: `CLAUDE.md`, plan state, ADRs 0001 to 0003, templates (#3).
- Step 0.4: Claude Code settings, hooks, slash commands, reviewer agents (#4).
- Step 1.1: Maven Wrapper, parent POM and BOM, ktlint, detekt, JaCoCo and
  enforcer in `task gate` (#5, ADR 0004).
- Step 1.2: `platform-kernel` v0 (#6).

## Decisions pending

None. ADRs 0001 to 0004 are accepted.

## Known problems

- Branch protection on `main` must be enabled by the owner in the GitHub UI:
  this session's GitHub access cannot change repository settings. The same
  access cannot delete remote branches, so merged branches stay until the
  owner enables "Automatically delete head branches".
- The name "Vivara" is already a registered trademark (a jewellery brand,
  including international registrations). Fine for a learning project; needs
  a legal check before any commercial use.

## Next three steps

1. Step 1.4: `platform-testing` v0 with the ArchUnit hexagonal rules.
2. Block 1 check, learning note, report to the owner; then block 2 (cluster
   and GitOps) in a new session.
3. Spring MVC adapter for `Problem` with the first service (block 4).
