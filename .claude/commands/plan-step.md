---
description: Write the step brief for the next step of the current phase
---
1. Read `CLAUDE.md`, `docs/plan/state.md` and the current phase checklist in `docs/plan/`.
2. Pick the next unchecked item (or the step named here: $ARGUMENTS).
3. Write its brief from `docs/plan/step-brief-template.md` into
   `docs/plan/briefs/` (one file per phase from phase 1). Every acceptance
   criterion must be testable; name the test that will prove it.
4. Size the step to one pull request of about 400 changed lines. Split it if larger.
5. List ADRs the step needs. If the step needs anything in the "stop and ask"
   list of `CLAUDE.md`, stop and ask the owner.
6. Update the "Step in progress" section of `state.md`.
