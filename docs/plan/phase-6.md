# Phase 6: AI

Exit gate: an evaluation set with a recorded accuracy report; the cost of a scan
is measured; all tests pass with mocked vendors.

Briefs: [`briefs/phase-6.md`](briefs/phase-6.md). Design:
[ADR 0014](../adr/0014-food-from-photos-and-words.md).

## Steps

- [x] Step 6.1: phase plan, ADR 0014 and prompt library
- [x] Step 6.2: photo-analysis: questions, queue, quotas, spending limit, feedback, both models
- [x] Step 6.3: web app: photo or words, corrections, confirmation
- [x] Step 6.4: evaluation set and accuracy report
- [x] Step 6.5: end-to-end journey and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| Evaluation set with a recorded accuracy report | [Report](../evaluation/README.md) of 40 weighed dishes and 20 sentences: 75% of the food by weight is recognised, but the weights are worse than a constant guess |
| Cost of a scan measured | Same report: nothing but 65 seconds of 4 cores with the open model; the same tokens would cost about $0.0002 with Claude Haiku 5.5 and $0.009 with Claude Opus 5.6, an estimate |
| All tests pass with mocked vendors | `ModelsTest` in `services/photo-analysis/adapters-out` with servers that answer like Ollama and Claude; no test in `task gate` asks a real model |
| A person takes a photo, corrects it and sees it in the diary | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51340815503/job/158611309033), job "nutrition end to end", with the stand-in as model |

The exit gate asks for a report, not for a good one. What the numbers mean for real users is under
"Known problems" in [state.md](state.md).

## Left out on purpose

Meal plans and recipe ideas from a model, a coaching chat, voice, labels and menus on photos, summaries for
professionals, embeddings for food search, several models at once. The feature catalog keeps them.
