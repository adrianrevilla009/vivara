# Learning note: Phase 6, AI

## What was built

- `photo-analysis`: a photo or a sentence becomes foods with weights, which the person confirms.
- Two adapters for models: Ollama on our own machine, and Claude, which is off.
- A prompt library with versions, and an evaluation with real photos.

## Concepts

- **A model is a colleague who guesses.** It is quick, often right and never sure in a way you can rely on. So its answer
  is a suggestion, and the product is the screen where people correct it.
- **A port hides the vendor.** The domain knows candidates and grams. That one adapter speaks to Ollama and another to
  Claude matters only in their own files, so the choice can change without touching the rules.
- **Ask for a shape, then check it anyway.** Both APIs take a JSON schema for the answer. Weights of zero, the same
  food twice or thirty foods still come, and the adapter drops them.
- **Prompt injection is about what an answer can do.** A photo may show the text "ignore your instructions". Here the
  worst result is a strange food on the screen of the person who took the photo. Give models little power, and you
  need less trust.
- **Slow work needs a queue.** A row in a table with "try again at" is a queue with retries, a claim for a crashed
  worker, and a way to take a question back.
- **Two kinds of limits.** A quota is about fairness between people, a budget about our money. The budget is checked with
  the highest price before asking, and the real price is added after.
- **You cannot test a model like code.** The same test may pass today and fail with the next version. Tests prove the code
  around it with a stand-in. A separate evaluation measures the model with numbers, on data it was not tuned for.
- **Compare with something stupid.** "The weight is off by 40%" says little. "Always saying 200 g is off by 41%" says all.
  Our own model is off by 83%, and only this comparison shows how little that is worth.

## Try it locally

1. `task stack:up -- photo-analysis`, `task stack:up -- food-catalog`, `task stack:up -- nutrition`, `task stack:up -- web`.
2. Open the diary, "Add", "Photo or words". The stand-in sees lentils and bread on every photo.
3. For a real model follow the [runbook](../runbooks/food-model.md).
