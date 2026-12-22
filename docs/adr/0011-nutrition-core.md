# ADR 0011: Nutrition core

- Status: accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 3 brings hundreds of thousands of foods from outside sources, a diary
that is health data, and dashboards. The plan fixes the services (`food-catalog`,
`data-loader`, `nutrition`, `query-service`) and leaves open how foods travel
between them, who may see a diary, and what the sources allow.

## Decision

- **Foods are per 100 g or 100 ml**, whatever the source says. Amounts are exact
  decimals in the unit of the nutrient; a value the source does not give is
  absent, never zero, and a total says when it is incomplete.
- **Global foods belong to the platform tenant** (all zeros). A row-level security
  policy lets every tenant read them and nobody but the import write them. Foods
  of a tenant or of one person live in a table of their own, seen only by their owner:
  a policy that compares tenants would keep PostgreSQL from using the search index.
- **Search stays in PostgreSQL**: full text in Spanish and English without accents,
  and trigrams for typing errors. OpenSearch only if the budget (p95 200 ms) fails.
- **The loader sends batches of foods as events** (up to 100 per event) through its
  outbox; the loader leaves out what did not change, and the
  catalog upserts by source and source id unless it has the food from the same load or
  a newer one. No service gets a bulk write API or a credential for another's database.
- **The diary copies the nutrients** of a food when it is logged. A later correction
  of the food does not rewrite the past. The nutrition service asks the catalog
  over HTTP with the caller's own token, so it sees what the caller may see.
- **A diary is seen by its owner only**: row-level security binds tenant and person.
  Logging needs the consent `HEALTH_DATA`, which arrives as an event from the
  identity service; without it the answer is 403. After a withdrawal the owner can
  still read and delete, not add. A yes counts for its version of the text only. The
  topic `vivara.identity.user.v1` keeps its events for ever, because a service that
  starts later has to know every consent; every read of a diary goes to the access log.
- **A diary day travels as a whole**: `DiaryDayChanged` carries the day's totals and
  a revision, so the read model keeps the newest and needs no sums of its own.
- **The query service uses PostgreSQL**, not MongoDB: the read model is a table of
  days, and a second database costs memory and brings nothing yet.
- **No BFF yet**: each screen reads from one or two services.
- **Sources and licences**: every food keeps source, source id, licence and time of
  import. USDA FoodData Central is public domain. Open Food Facts is ODbL: we show
  the attribution, and a published derived database must be ODbL too. BEDCA allows
  personal and educational use with attribution, forbids changing the data and asks
  for a permit for anything else; AESAN's file states no licence. Neither is
  loaded yet; once added, they are off by default and never leave the installation. No data is committed.

## Alternatives considered

- An import API on the catalog: needs service credentials and retries of its own,
  while the outbox already delivers at least once.
- One event per food: hundreds of thousands of outbox rows for a single load.
- Diary entries that point to the food: a correction would change past days.
- Diary shared with the staff of the tenant: needs the assignment of clients to
  staff, which does not exist yet. Until then, nobody but the owner.

## Consequences

Kafka holds day totals, which are health data, for as long as the topic keeps them;
erasure in phase 9 has to cover topics,
among them the one of people and consents, which has no end of retention. A consent takes a moment to arrive, so the
first entry right after it may be refused. If the catalog is down, foods cannot be
logged, but the diary can be read and quick entries still work.
