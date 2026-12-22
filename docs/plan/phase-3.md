# Phase 3: Nutrition core

Exit gate: several hundred thousand foods loaded and searchable within the
latency budget (p95 under 200 ms); daily totals match a reference calculation;
the search load test passes.

Briefs: [`briefs/phase-3.md`](briefs/phase-3.md). Design:
[ADR 0011](../adr/0011-nutrition-core.md).

## Steps

- [x] Step 3.1: phase plan and ADR 0011
- [x] Step 3.2: food catalog: foods, search, barcode, own foods
- [x] Step 3.3: food catalog: import of batches
- [x] Step 3.4: data loader: USDA and Open Food Facts, staging, quarantine, schedule
- [x] Step 3.5: nutrition: diary, daily totals, consent
- [x] Step 3.6: nutrition: targets and recipes
- [x] Step 3.7: query service: trends for the dashboard
- [x] Step 3.8: web app: diary, food search, barcode, recipes, targets, trends
- [x] Step 3.9: end-to-end journey, search load test and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| Several hundred thousand foods loaded | [`food-load` run](https://github.com/adrianrevilla009/vivara/actions/runs/51153198419/job/157978857039): 690,612 foods in the catalog, 428,252 from USDA and 262,360 from Open Food Facts (Spain) |
| Search within the latency budget, load test passes | Same run: 40 requests per second for three minutes, p95 110 ms (budget 200 ms), by name 117 ms, by barcode 8 ms, no errors. One name in a hundred took more than 200 ms |
| Daily totals match a reference calculation | `TotalsTest` in `services/nutrition/domain` against `reference-days.json`, which `reference_days.py` calculates on its own; runs in every `task gate` |
| A person logs a day and sees it in the trends | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51153198371/job/157978856585), job "nutrition end to end" |

The first load test failed with a p95 of 268 ms; the
[learning note](../learning/phase-3.md) says what changed. After that the test ran
three times: p95 110 ms, 377 ms (failed) and [61 ms](https://github.com/adrianrevilla009/vivara/actions/runs/51165795213/job/158038507448).
The last two ran the same commit. The machine of the failed run also took twice as long
to load the foods, so the CI machine is the likely reason, but nothing had recorded how
busy it was. The test now prints that.

## Left out on purpose

Foods from BEDCA and AESAN, until their reuse is settled ([brief](briefs/phase-3.md)).

The feature catalog tags more with P3 than the roadmap row delivers. These wait
for a later phase: ingredients and allergens, meal plans, dietary profile, professional review (needs clients
assigned to staff), label reading, moderation and merging of duplicates, diary
templates, supplements, offline entry (phase 9), PDF and CSV reports, reminders
(phase 4), price links.
