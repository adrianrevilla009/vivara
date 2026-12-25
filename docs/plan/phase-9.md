# Phase 9: Hardening and extras

Exit gate: all budgets met; the restore drill succeeds; export and erasure are verified for every service that
holds personal data.

Briefs: [`briefs/phase-9.md`](briefs/phase-9.md). Design: [ADR 0017](../adr/0017-export-and-erasure.md),
[ADR 0018](../adr/0018-public-api-and-webhooks.md), [ADR 0019](../adr/0019-offline-diary.md) and
[ADR 0020](../adr/0020-backups-and-restore.md).

## Steps

- [x] Step 9.1: export and erasure in every service and in the web app
- [x] Step 9.2: public API: keys for tenants, limits, documentation
- [x] Step 9.3: webhooks
- [x] Step 9.4: the diary works offline
- [x] Step 9.5: backups and the restore drill
- [x] Step 9.6: load and resilience runs
- [x] Step 9.7: [security review](../security/README.md), accessibility audit and exit gate

## Exit gate

Measured on 2026-12-25 on the runners of GitHub (4 cores, 16 GB), each time with a cluster of its own.

| Criterion | Evidence |
| --- | --- |
| Reads under 200 ms and writes under 400 ms (p95), errors under 0.5% | [`load`, day](https://github.com/adrianrevilla009/vivara/actions/runs/51717237574/job/159875124995): reads 9 ms, writes 11 ms, no error in 7,202 requests of bookings and diaries. [`load`, foods](https://github.com/adrianrevilla009/vivara/actions/runs/51717237574/job/159875125245): search 29 ms and barcodes 7 ms with 690,642 foods, no error in 7,200 requests |
| No event lost or counted twice | [`load`, crashes](https://github.com/adrianrevilla009/vivara/actions/runs/51717237574/job/159875125316): while four services, Debezium, Kafka and PostgreSQL were killed one after the other, 4,320 diary entries and 1,350 bookings were confirmed. Each is there once, also in the read model; 140 requests were sent again, and the longest wait was 12 seconds. The day under load ends with the same comparison |
| The restore drill succeeds | [`recovery`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125466): PostgreSQL and MongoDB were deleted with their volumes and came back as of a second of our choice, with the same 2,387 rows in 119 tables and collections. It took 235 seconds. What came later is gone, whoever left later was forgotten again, and the app went on |
| Export and erasure in every service that holds personal data | A person takes their data along and leaves, then every database is searched for them (`tests/e2e/leaving.sh`): `identity`, `tenant` and `audit` in [people](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125606); `food-catalog`, `nutrition`, `query-service` and `photo-analysis` in [nutrition](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125550); `booking` and `notification` in [booking](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125149); `billing` in [commerce](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125603); [`video-sessions`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125600), [`chat`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125542), [`training`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125612) and [`integration`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125428) |
| Public API and webhooks | [`public API`](https://github.com/adrianrevilla009/vivara/actions/runs/51717237616/job/159875125428): `web/e2e-cluster/public-api.spec.ts` |
| Offline diary | `web/e2e/offline.spec.ts`, in every gate |
| Security review | [Findings](../security/README.md): nine fixed, the open ones listed |

## Accessibility audit

Each page is opened by Playwright on a phone and a computer. `violations()` in `web/e2e/test.ts` then asks axe, walks through
the page with the Tab key alone, and makes the window as narrow as at 400% zoom. One problem was found and fixed: while somebody went back through a
long page with the keyboard, the sticky header covered what had the focus. What a test cannot tell, such as whether a
text is understood with a screen reader, needs people who use one, before real users come.
