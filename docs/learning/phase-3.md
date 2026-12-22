# Learning note: Phase 3, Nutrition core

## What was built

- `food-catalog`: foods for everybody and foods of one's own, search in Spanish
  and English, barcodes.
- `data-loader`: reads USDA FoodData Central and Open Food Facts, sets bad
  records aside and sends only what is new or changed.
- `nutrition`: the diary with daily totals, targets and recipes.
- `query-service`: the days of a period with goals and averages.
- Web app: diary, food search with a barcode camera, recipes, targets, trends.
- In CI: a nutrition journey through all services in a browser, and a weekly
  load of the real foods with a search load test.

## Concepts

- **Unknown is not zero.** A food that does not state its fibre makes the
  day's fibre "at least" so much. The total carries the names of the incomplete
  nutrients, from the database to the screen.
- **A snapshot in the diary.** An entry keeps the nutrients it had when it was
  logged. A correction of the food in the catalog does not rewrite last month.
- **Whole-state events with a revision.** `day-changed` carries the whole day.
  The reader keeps the highest revision, so lost order and repeats do no harm.
- **Staging before sending.** The source goes to a table first; only then the
  difference leaves. An interrupted load starts again without sending twice.
- **Search in PostgreSQL.** Stems in two languages, prefixes for the unfinished
  word and trigrams for typing errors, each with a GIN index. Row-level security
  decides whether such an index can be used at all: the operator has to be
  leakproof, or the policy has to be a constant.
- **An open load model.** k6 sends a fixed number of requests per second, no
  matter how slow the answers are. With a fixed number of users a slow server
  would get less load and look better than it is.
- **Consent is a precondition.** The diary keeps its own copy of the consent,
  fed by events, and writes nothing without it.

## What went wrong, and the lessons

- A merge left conflict markers in the changelog and the plan, and every check
  was green. Markdown has no compiler; the gate now looks for markers.
- `2,000` typed in the English web app was read as 2, because a comma counted
  as a decimal point everywhere. The reviewer found it; the numbers in my tests
  had all been small.
- Shares of 100% each with a sum over `Int` overflowed for absurd input. Bound
  every number before calculating with it.
- The search took 74 ms (p95) with half a million invented foods on a quiet
  machine, and 268 ms with the real ones on a small database next to everything
  else. Common words have their foods all over the table. The search now looks
  at names that begin like the text first and goes further only when it has to.
- The loader sent the second source ever slower, nine minutes for
  fewer foods than the first source sent in two. Each batch asked for "the first unsent foods" and read past all the
  foods sent before, whose index entries stay while any older snapshot is open.
  My first guess, old statistics, changed nothing when measured. Batches now start
  behind the last one.

## Try it locally

```bash
task cluster:reset
task stack:profile -- min
task stack:up -- otel-collector
task stack:up -- query-service   # brings nutrition and food-catalog along
task stack:up -- web
tests/e2e/nutrition.sh
```

The real foods, about an hour with the downloads:

```bash
task stack:up -- food-catalog data-loader
tools/scripts/install-tools.sh k6
tests/load/food-search.sh
```
