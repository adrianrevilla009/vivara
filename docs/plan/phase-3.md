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
<<<<<<< HEAD
- [x] Step 3.4: data loader: USDA and Open Food Facts, staging, quarantine, schedule
=======
- [ ] Step 3.4: data loader: sources, staging, quarantine, schedule
>>>>>>> origin/main
- [ ] Step 3.5: nutrition: diary, daily totals, consent
- [ ] Step 3.6: nutrition: targets and recipes
- [ ] Step 3.7: query service: trends for the dashboard
- [ ] Step 3.8: web app: diary, food search, barcode, recipes, targets, trends
- [ ] Step 3.9: end-to-end journey, search load test and exit gate

## Left out on purpose

Foods from BEDCA and AESAN, until their reuse is settled ([brief](briefs/phase-3.md)).

The feature catalog tags more with P3 than the roadmap row delivers. These wait
for a later phase: ingredients and allergens, meal plans, dietary profile, professional review (needs clients
assigned to staff), label reading, moderation and merging of duplicates, diary
templates, supplements, offline entry (phase 9), PDF and CSV reports, reminders
(phase 4), price links.
