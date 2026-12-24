# ADR 0016: Training and files of health data

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 8 lets people log workouts, follow programs, compare results and take in what their phone or watch
measured. The plan fixes one service `training` with PostgreSQL, opt-in leaderboards and files instead of a direct sync. It leaves
open who sees what, where records come from, and how a file can come twice.

## Decision

- **What somebody did is theirs alone.** Workouts, results and figures are health data: they need the consent, and row-level
  security binds them to the person, not only to the tenant. Staff see how many sessions of a program were done, while the
  consent is in force, and the access log says who looked. What people read of themselves is not logged.
- **Leaderboards are off until a person turns them on**, under a name they choose. One policy asks three questions:
  shown, consent in force, still a member. When one ends, all results are hidden in the same moment, old ones too. Whoever
  takes the consent back or leaves has to choose it again. Nothing is
  copied to another table that could be forgotten.
- **Records are worked out, not stored.** They come from the workouts at the time of asking, so a change or a deletion
  needs no repair. A person has some thousand sets at most, which PostgreSQL reads in milliseconds.
- **A given program is a copy**, as an invoice keeps its price.
- **Benchmarks are code.** FRAN or HYROX mean the same everywhere; a table would let them differ.
- **Files are read as a stream, in the request, and never stored.** An export can have millions of records and holds far more
  than we need. We keep a sum or a mean for each day and kind, and for workouts length, time, energy and heart rate. Where somebody
  ran is not kept.
- **Taking in twice is harmless by meaning, not by a hash of the file**, because the next export of the same phone is a new
  file with old days. A day and kind has one figure; a workout is known when one begins within two minutes of it.
- **A hand beats a watch.** What somebody noted stays, whatever a file says.
- **A night belongs to the day it ends on.** A watch writes it in parts, so sleep that ends after six in the evening counts for the next day.
- **Steps are counted by one device a day**, the one with the most, because phone and watch count the same steps.
- **Readers are our own code** on the XML reader of Java and the public description of FIT. The official FIT
  library is not open source, and we need five fields of it.
- **The calendar is put together in the browser** from the services that already answer. One part that is away does not hide the
  others, and no service learns what another knows.

## Alternatives considered

- Keeping records in a table: faster to read, and wrong after the first forgotten case.
- A leaderboard as a projection of its own: withdrawing would then depend on an event that may be late.
- Storing the file and reading it in the background: no waiting on the page, but a copy of somebody's whole health history
  lies around until it is deleted. Two hundred megabytes take well under a minute to read.
- Letting coaches read workouts: useful, but it needs a consent of its own that says so. The owner may decide on it.

## Consequences

An import holds a request open for up to five minutes, which the route allows. A longer upload has to start again, without harm.
What somebody deletes comes back with the next export that still holds it, because we keep no trace of it. Two workouts of the same person that begin within two minutes are one. A tenant cannot change a benchmark; it publishes a
workout of the day instead.
