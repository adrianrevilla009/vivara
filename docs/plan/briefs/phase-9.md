# Phase 9 briefs

## Step 9.1: export and erasure

Goal: people can take everything along, and can be forgotten.

Acceptance criteria:
1. One file holds what every service has about a person, in all their centres. A part that is missing is named.
2. Nobody deletes an account with an old sign-in or without typing the word. Repeating the request changes nothing.
3. After the erasure no table and no collection holds the id of the person, except those that ADR 0017 names. A test
   writes the person into every table first, so a new table cannot be forgotten.
4. Whoever goes makes room: seats, waitlists, appointments and memberships are given back, and others hear of it.
5. A service that is down is asked again; an alert says when an erasure takes more than three days.
6. In a cluster, after every journey: one of its people takes the file, leaves, cannot sign in any more, and no store names
   them.

## Step 9.2: public API

Goal: a centre connects its own tools.

Acceptance criteria:
1. An administrator makes a key with chosen permissions, sees its secret once, and can end it. Everything is in the audit trail.
2. A key works for one tenant and its permissions only, and for nothing that belongs to a person.
3. Each tenant has a limit of requests; above it the answer is 429 and says when to try again. Others do not notice.
4. A page documents the operations from the contracts, with examples that work.

## Step 9.3: webhooks

Goal: a centre's tools hear of what happens.

Acceptance criteria:
1. An administrator names an address and events. Each delivery is signed, and the receiver can check it with the secret.
2. A delivery that fails is tried again for a day with growing pauses; each can be seen and sent again.
3. Addresses inside the cluster, or that turn into one after a lookup or a redirect, are never called.
4. An address that fails for days is switched off, and the administrator sees it.

## Step 9.4: offline diary

Goal: the diary works in the supermarket's basement.

Acceptance criteria:
1. The app opens without a connection, and shows the last days and the foods used lately.
2. Entries that are made, changed or deleted offline are shown as waiting and arrive once, in order, when the connection is back.
3. What cannot be accepted any more is shown to the person, who decides.
4. Signing out, another tenant and withdrawing the consent leave nothing on the device.

## Step 9.5: backup and restore drill

Goal: a lost database is not the end.

Acceptance criteria:
1. PostgreSQL and MongoDB are saved to an object store by schedule and the log of changes in between.
2. The drill deletes the databases, restores them and compares what is there with what was there; the time and the loss are written down.
3. Somebody who was erased after the backup is forgotten again.
4. An alert says when the newest backup is too old.

## Step 9.6: load and resilience

Goal: the numbers of the plan are measured, not hoped for.

Acceptance criteria:
1. Booking, diary and food search under the load for this hardware: p95 of reads under 200 ms, of writes under 400 ms, errors under 0.5%.
2. While requests come in, pods of a service, Kafka and the connector are killed one after the other: no event is lost and none counts twice.

## Step 9.7: reviews and exit gate

Acceptance criteria:
1. A security review of all services against the OWASP API Top 10, with findings fixed or written down.
2. Every page passes axe, works with the keyboard alone and at 400% zoom.
3. The exit gate has a link to each piece of evidence.
