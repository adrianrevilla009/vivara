# ADR 0017: Export and erasure

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

People can ask for everything that is stored about them, and can ask to be forgotten. Thirteen services and Keycloak hold something, in two
kinds of databases, bound to a tenant by row-level security. Services do not call each other. A service that is added later must not
be able to forget this.

## Decision

- **Export: the browser asks every service.** Each one answers `GET /v1/me/data` for the signed-in person, with its rows as they are,
  and the web app joins them to one JSON file. What a service notes only to do its work is not
  in it: who is a member, and which hours are taken, which the tenant and the appointments say already. No service sees what another holds, and nothing waits on a disk to be downloaded. A
  service that is away is named in the file and on the page.
- **Erasure: one wish, many answers.** `identity` keeps the wish and publishes it. Every service erases in one transaction with its
  answer in the outbox. `identity` asks again after an hour until all have answered, and an alert says when it takes three days.
- **Two rounds.** A token lives five minutes longer than the account, and events of the first round are still on their way. The second round
  an hour later finds what they left.
- **The whole person, in one transaction.** Policies by tenant hide the other tenants. The transaction sets a person
  instead, and extra policies on the tables let exactly these rows through. Nothing gets around row-level security.
- **Tests fill every table.** `PersonTraces` reads the catalog of the database and writes a person into each column that could name one, also
  in tables that were added yesterday. After the erasure it looks for the id in every row.
- **Deleting needs a fresh sign-in**, at most ten minutes old, and a typed word.
- **What stays, and why:** invoices, purchases, memberships, credits and what they paid for,
  for six years, because the law asks for them; the audit trail, because it protects the
  centres; and the erasure itself, so that a restored backup can forget again. All of them hold an id. With the account gone,
  nothing says whose id it was.
- **Messages of others stay.** What the person wrote in a chat loses its text and its author; the numbers stay, because others count on them.
- **Centres stay** when their only administrator leaves. An operator can invite another one.

## Alternatives considered

- A service that collects the export: it would read everybody's health data from one place.
- Calls from `identity` to the others: they fail together, and every new service changes `identity`'s code.
- Encrypting each person's data with a key of their own and deleting the key: also covers backups, but every query over
  encrypted columns stops working, and a lost key is a lost diary.
- Foreign keys with `ON DELETE CASCADE` from one table of people: works inside one service only.

## Consequences

- A new service with personal data declares its `ErasableData`, and its name goes into `vivara.erasure.services`.
- Kafka keeps the wish and the answers: ids, no names. Topics that keep messages for ever hold ids too.
  The topics of `nutrition` hold totals and targets of a day, which are health data, under an id for seven days more.
- The name of who wrote stays up to 30 days in the notifications of those who got the message, as it does in their mail.
- Backups hold a person until they expire. After a restore the erasures since the backup are asked for again (see the runbook of `identity`).
- An open invitation to the address of the person in another centre ends by itself after its seven days.
- Mail that was sent is out of our hands.
