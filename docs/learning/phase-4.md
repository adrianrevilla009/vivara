# Learning note: Phase 4, Booking and notifications

## What was built

- `booking`: places, weekly and single classes, bookings with rules, a waitlist that moves
  by itself, check-in by code and calendar files.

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
