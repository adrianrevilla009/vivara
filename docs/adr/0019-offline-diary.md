# ADR 0019: The diary without a connection

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

People log food in places without a connection. Until now nothing personal stays in the browser: tokens are in memory only (ADR 0009). A
diary that works without a connection needs health data on the device, a page that opens without a server, and a login that nobody can
check. And what is written twice, late or in another order must not end up twice in the diary.

## Decision

- **Off until somebody asks for it,** per device, on the diary page. The page says that whoever opens the browser can read it.
- **What is kept:** the last seven days, and the changes that wait, in one record of IndexedDB. No token, nothing of other services.
- **It goes** with a sign-out, another person or tenant, a withdrawn consent, a deleted account, or a click. A sign-out with
  changes that wait leads to the diary first, which says what would be lost.
- **One layer between the pages and the network.** `throughDevice` answers the four operations of the diary. Pages and forms are the same with and
  without a connection, and do not know it.
- **Changes are sent in order, one at a time, each with its own idempotency key.** An entry that has not left yet is changed in its place. One
  that was sent without an answer waits for it. Only one tab sends.
- **A refused change is not dropped.** The page shows it, and the person tries again or discards it.
- **Without a connection nobody signs in,** so the app shows the diary of the device alone, with foods of the last days and entries by hand. When the
  connection is back it signs in by itself.
- **The service worker** keeps the files of the app, from a list that the build writes, and never an answer of a service.

## Alternatives considered

- Keeping the refresh token, so that the app stays signed in: a script that gets into the page could take it along.
- Encrypting the record with a key in the same browser: whoever opens the browser has both. A PIN of our own would be a second
  login that people forget.
- Workbox and a sync library: more code than the hundred lines that this needs, and their rules would still be ours to write.
- Background sync of the browser: only Chromium has it, and it would need a token in the worker.
- The whole diary and the food catalog on the device: too much health data for a rare case, and 690,000 foods.

## Consequences

- On a device that is stolen while unlocked, seven days of the diary can be read. The switch is off by default for that reason.
- Without a connection only foods of the last days can be found. Anything else is an entry by hand.
- When the session ends on the server, the record stays until the person signs in again, so that nothing that waits is lost.
- The browser may delete the record when its disk is full. What had been sent is on the server.
