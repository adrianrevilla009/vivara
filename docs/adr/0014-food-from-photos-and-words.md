# ADR 0014: Food from photos and words

- Status: accepted
- Date: 2026-12-23
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 6 lets people log a meal with a photo or a sentence. The plan fixes a local open vision model through Ollama, a
Claude adapter that stays off, quotas for each plan, spending limits, and a person who confirms. It leaves open which
model, how to wait for one that is slow, what to keep, and how to know whether the answers are any good.

## Decision

- **One service, `photo-analysis`, for both ways.** A photo and a sentence lead to the same thing: foods with grams
  and a confidence. A correction in words ("no bread") is a sentence with the answer before it.
- **A question is a job.** The request answers at once with an id, and the app looks again every second. A worker asks
  the model, outside of any transaction, one question at a time.
- **The person decides.** The app shows the guesses, finds each one in the food catalog, and logs only what was
  confirmed. The service cannot write into the diary.
- **What the person changed is the feedback.** It is compared with the guess and published as numbers.
- **Photos are kept as short as possible.** They are drawn anew without metadata and deleted with the answer. Sentences and
  answers stay for 90 days, or until the person takes back the consent for health data.
- **Two limits.** Questions are counted for the person's day (30) and the tenant's month (100, 2,000 or
  20,000 by plan). Money is counted for the platform's month, and the limit is zero until somebody raises it.
- **`qwen3-vl:2b-instruct-q4_K_M`** is the model to begin with: Apache 2.0, 1.9 GB, sees pictures, speaks Spanish and
  English, and runs without a graphics card.
- **Prompts are files with versions** in `docs/prompts`, bundled into the service. The version is stored with every answer.
- **The accuracy is measured, not assumed.** A workflow asks the real model about 40 photos of the open data set
  Nutrition5k, where every ingredient was weighed, and about 20 sentences, and the report is kept in `docs/evaluation`.
- **Tests never ask a real model.** The adapters are tested against servers that answer like Ollama and Claude, and
  clusters use a stand-in (`model-fake`).

## Alternatives considered

- Waiting inside the request: the gateway and phones give up long before a processor has read a photo.
- Kafka instead of a table for the queue: the photo would have to travel or be stored elsewhere, and a question
  that was taken back could not be removed.
- Logging the guess at once and correcting it later: totals would be wrong whenever nobody looks.
- Object storage for photos: worth it when photos stay; here they live for seconds.
- The energy from the model: it would invent numbers that the food catalog knows.
- A service for conversations: the only conversation needed is "no, it was rice".

## Consequences

On a processor an answer takes a while, and the queue is as fast as one model. The app says so. A small model errs often;
the [evaluation](../evaluation/README.md) says how often, and the screen asks people to check the weight above all. Claude
would need the owner's decision, a new text for the consent and an agreement about the data
([runbook](../runbooks/food-model.md)). Menus, recipes from links, coaching and voice are not part of this.
