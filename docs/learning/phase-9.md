# Learning note: Phase 9, hardening

## Export and erasure

- **Row-level security has two sides.** It hides other tenants from a request, and it also hides them from an erasure that has to reach
  them. Instead of switching it off for that, a second policy opens exactly the rows of one person for one transaction.
- **Tests that read the catalog.** A list of tables in a test is right until somebody adds a table. A test that asks the database which
  tables there are is right tomorrow as well.
- **Eventually is a process, not a hope.** Asking twelve services through Kafka means that one can be down. Somebody has to
  remember the question, ask again, count who is late and tell a person about it. Here that is `identity`.
- **Erasing has a race.** While services erase, others still send events about the person. A second round after an hour is
  simpler than an order between twelve services, and it can be proven.
- **Backups remember.** What was erased yesterday is in the backup of last week. The list of erasures is the one thing to keep, so that
  a restore can be followed by the same erasures.

## Public API and webhooks

- **Client credentials instead of own keys.** A key is a client of the identity provider. The services check a normal token, and nobody
  here writes code that compares secrets.
- **Closed by default.** One interceptor refuses the tokens of programs everywhere, and one annotation opens a handler. A forgotten
  annotation is a refused request, not a leak.
- **Server-side request forgery.** Whoever may tell a server which address to call can make it call its neighbours. Checking the text of the address
  is not enough, because a name can lead anywhere, and somewhere else a second later. So the lookup, the check and the connection use one answer.
- **At least once is a promise to both sides.** The sender repeats until it hears a yes. The receiver has to remember ids.
  "Exactly once" does not exist between two companies.
- **Never call others inside a transaction.** A slow tool would hold a connection to the database for ten seconds. Claim, call, note.
- **Headers that a gateway makes** are worth nothing if callers can send them too. Remove them first.

## The diary without a connection

- **Put the difference in one place.** The pages ask as always, and one function decides whether the network or the device answers. The
  alternative is an `if (offline)` in every form.
- **`navigator.onLine` says whether there is a network, not whether it works.** The last request knows better.
- **An idempotency key is what makes a queue safe.** Without one, a lost answer means choosing between twice and never.
- **"Sent, no answer" is a state of its own.** It is neither waiting nor done, and changing such an entry would send another body under the same
  key.
- **A service worker is a program that outlives the page.** It decides about every request, so it should say early which ones it leaves alone.

## Backups and restore

- **A backup nobody restored is a hope.** The drill deletes everything and compares every table, on every change that could break it.
- **Two numbers matter:** how much may be lost (recovery point) and how long it may take (recovery time). The log decides the first, the
  size of the copy the second.
- **A copy plus a log is a time machine.** The copy says where to begin, the log leads to any second after it.
- **Restore a system, not a database.** The outbox connector remembers a place in a log that does not exist any more, consumers are
  ahead of their own tables, and erased people are back. Each needs its own answer.
- **Idempotent consumers pay off here.** Going back a few minutes in every topic is safe, so nobody has to find the exact place.
- **An overlap is cheaper than precision.** Each part of the oplog holds fifteen minutes and is taken every five.

## Load and crashes

- **Measure from outside, compare inside.** Load tests say how fast answers come. Whether each confirmed entry exists once is
  another question, and only the databases answer it.
- **A budget belongs to a machine.** The same code is three times as slow on a busy neighbour, so the run writes down the machine too.
- **Kill things while people work.** A restart without traffic proves nothing about what was half done.

## Security and accessibility reviews

- **Trusting a header is trusting the caller.** `X-Forwarded-Host` decides which address a mail links to. Fix the address, or remove the
  header where the outside begins.
- **Count what is skipped too.** To find the next entry of a zip, the one before it is unpacked, whoever wants it or not.
- **Limits have an owner.** Each thing that costs time or reaches a person needs a number for one person, not only one for all,
  or one person uses up everybody's.
- **A checker finds rules, not people.** axe cannot see that a sticky header covers the focus. Pressing Tab through the page does.

## Try it locally

A cluster from before this phase does not know the client of `integration`: begin with `task cluster:reset`.

1. `task stack:up -- booking integration web`, then "Other tools" in the menu of an administrator; the
   [how-to](../../services/integration/docs/how-to.md) has commands. The address
   `http://webhook-fake.vivara-webhook-fake.svc:8080/me` keeps what it gets.
2. `task stack:up -- web` and some services, then sign in and use them.
3. Open the menu with your initials, "Your data", and download the file.
4. Do not delete the account `demo`: the cluster makes it only once. Invite yourself with another address, read the
   mail at https://mail.vivara.localhost, and delete that one. The answers of services that do not run on your laptop stay open; that is harmless.
5. In the diary, "Keep the diary on this device", then switch the network off in the browser's developer tools and
   reload.
6. `task stack:up -- backup`, write something, note the time in UTC, write something else, wait five minutes, then
   `task restore -- <the time>`.
