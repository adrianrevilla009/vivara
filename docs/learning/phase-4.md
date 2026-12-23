# Learning note: Phase 4, Booking and notifications

## What was built

- `booking`: places, weekly and single classes, bookings with rules, a waitlist that moves
  by itself, check-in by code and calendar files.
- `notification`: email and web push, reminders, preferences and quiet hours, retries.

## Concepts

- **Lock the row that everybody wants.** Two hundred people want the last twelve seats.
  `SELECT ... FOR UPDATE` on the session makes them wait for each other, and each then sees
  the seats the one before took. The rules stay plain Kotlin and never think about threads.
- **An aggregate is what changes together.** `Roster` is a class with its bookings: "no
  more than twelve" and "the first in line moves up" are true or false for all of them at once.
- **Local time is data.** "Every Monday at 18:00 in Madrid" is a rule, not an instant.
  The instant is calculated per date, so the class stays at 18:00 across a clock change.
- **Exclusion constraints.** A unique index compares for equality; `EXCLUDE USING gist` compares
  with any operator, here "same room and overlapping times". PostgreSQL then refuses the clash
  even if two staff members plan at the same moment.
- **Claim, send, note.** Sending inside a transaction holds a connection while a mail server
  thinks, and a rollback cannot take a mail back. So a message is claimed with a short
  update, sent outside, and noted afterwards. It may arrive twice, but it is never lost.
- **A dead letter needs a door.** After the last attempt a message is kept as failed, somebody
  is told (an alert), and there is a button to try again.
- **Never call an address that a stranger gives you.** A browser says where its push service is.
  Without a list of known services, the address could be the database of the cluster (SSRF).
- **Signing out has a second half.** A browser goes on showing messages after its person signed
  out, unless it lets go of its subscription. The app does that first, also when it is offline; the
  service learns it from the push service, which answers 410.
- **Web push is public cryptography.** The browser makes a key pair; the server agrees on a secret
  with a pair of its own for each message (ECDH), derives the keys (HKDF) and encrypts (AES-GCM).
