---
description: Check the phase exit gate and write the phase report
---
1. Read the exit gate for the current phase in `docs/plan/plan.md` (Phased roadmap)
   and the checklist in `docs/plan/phase-<n>.md`.
2. Verify each exit criterion with evidence: a passing CI run link, a test
   name, a demo command and its output. Do not mark anything you did not verify.
3. Run the documentation reviewer over the phase's changes.
4. Write `docs/learning/phase-<n>.md`: what was built, concepts introduced,
   what to try locally.
5. Update `state.md` (next phase, first three steps) and `CHANGELOG.md`.
6. Report to the owner: exit criteria with evidence, open problems, and what
   needs their machine. Do not start the next phase until they approve.
