# Phase 8: Training and progress

Exit gate: journeys pass end to end; leaderboards respect opt-in; imports are idempotent.

Briefs: [`briefs/phase-8.md`](briefs/phase-8.md). Design:
[ADR 0016](../adr/0016-training-and-health-files.md).

## Steps

- [x] Step 8.1: phase plan and ADR 0016
- [x] Step 8.2: training: exercises, workouts, records, progress
- [x] Step 8.3: training: programs, workouts of the day, benchmarks with HYROX, leaderboards
- [x] Step 8.4: training: body figures and files of Apple Health, FIT and GPX
- [x] Step 8.5: web app: training, timer, body and calendar
- [x] Step 8.6: end-to-end journey and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| Journeys pass end to end | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51670607270/job/159721767967), job "training end to end": `web/e2e-cluster/training.spec.ts`, from the first set to a program that a coach follows |
| Leaderboards respect the opt-in | Same job: a result shows only after its person chose a name for it, and is gone when the consent is taken back. `StoresTest` covers the other ways out |
| Imports are idempotent | Same job: the same file comes twice, and its workout is there once. `ChallengesAndFiguresTest` covers a newer export and a second source |

## Left out on purpose

Pictures and videos of exercises, and photos of progress (they need file storage with malware scanning), achievements and
challenges beyond the weeks in a row, goals for body figures, results per class, programs for whole groups, energy spent in the
diary, and direct sync with Apple Health or Health Connect (it needs an app of our own). The feature catalog keeps them.
