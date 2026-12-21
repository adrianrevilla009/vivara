# State

Updated: 2026-12-21

## Current phase

**Phase 0: Foundations.** Checklist: [`phase-0.md`](phase-0.md).

## Step in progress

Step 0.3: operating manual, ADRs and templates.

## Done

- Step 0.0: repository bootstrapped (MIT licence, README, editor settings).
- Step 0.1: pull-request pipeline, pinned tool versions, commit format check (#1).

## Decisions pending

None. ADRs 0001 to 0003 are accepted.

## Known problems

- Branch protection on `main` must be enabled by the owner in the GitHub UI:
  this session's GitHub access cannot change repository settings.
- The name "Vivara" is already a registered trademark (a jewellery brand,
  including international registrations). Fine for a learning project; needs
  a legal check before any commercial use.

## Next three steps

1. Step 0.2: `task doctor` and lefthook hooks (PR open).
2. Step 0.4: Claude Code settings, hooks, slash commands and reviewer agents.
3. Phase 0 exit check, then Phase 1 block 1 (build and libraries) after approval.
