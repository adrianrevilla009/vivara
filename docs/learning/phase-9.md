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

## Try it locally

1. `task stack:up -- integration web`, then "Other tools" in the menu of an administrator; the
   [how-to](../../services/integration/docs/how-to.md) has commands. The address
   `http://webhook-fake.vivara-webhook-fake.svc:8080/me` keeps what it gets.
2. `task stack:up -- web` and some services, then sign in and use them.
3. Open the menu with your initials, "Your data", and download the file.
4. Do not delete the account `demo`: the cluster makes it only once. Invite yourself with another address, read the
   mail at https://mail.vivara.localhost, and delete that one.
5. In the diary, "Keep the diary on this device", then switch the network off in the browser's developer tools and
   reload.
