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
- [ ] Step 9.7: [security review](../security/README.md), accessibility audit and exit gate

## Accessibility audit

Each page is opened by Playwright on a phone and a computer. `violations()` in `web/e2e/test.ts` then asks axe, walks through
the page with the Tab key alone, and makes the window as narrow as at 400% zoom. One problem was found and fixed: while somebody went back through a
long page with the keyboard, the sticky header covered what had the focus. What a test cannot tell, such as whether a
text is understood with a screen reader, needs people who use one, before real users come.
