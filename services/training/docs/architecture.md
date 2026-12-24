# Architecture note: training

```mermaid
flowchart LR
  person -->|workouts, results, figures| api[controllers] --> uc[use cases]
  staff -->|programs, workout of the day| api
  person -->|file of a phone or watch| api
  uc --> files[reader: Apple Health, FIT, GPX]
  uc -->|one transaction| db[(PostgreSQL)]
  db -->|outbox, Debezium| topic[[vivara.training.workout.v1]]
  identity[[consents]] --> listeners --> uc
  tenant[[memberships]] --> listeners
```

- **Records and progress** are worked out from the workouts when somebody asks. So changing or deleting a workout
  needs no second step, and an old workout logged today counts for its own day.
- **A program that is given is copied.** The person keeps what they got when staff change or remove the program. Staff
  see how many sessions were done, from a table that says nothing else.
- **Leaderboards** show only people who chose a name for it. The policies of the tables hold this, together with the
  consent for health data and the membership: when one of the three ends, the results are gone from every leaderboard
  at once, with no job that has to run.
- **Files** are read while they arrive and are never stored. A zip is not unpacked to a disk. Days get one figure for
  each kind; workouts are the same when they begin within two minutes. So a file can come twice, and a newer export of
  the same phone adds only what is new. What somebody noted by hand always wins.
- **Benchmarks** (FRAN, MURPH, HYROX and others) are in the code, because everybody means the same by them.

## Threats

| Threat | Answer |
| --- | --- |
| Staff or others read what somebody did | Policies of the tables bind workouts, results and figures to their person; the API has no way to ask for somebody else |
| Reading another tenant's data | Tenant only from the validated token; row-level security; a foreign id is a 404 |
| A zip that unpacks to far more than it weighs | At most 200 MB arrive and 4 GB are unpacked; nothing is kept in memory but sums |
| XML that points to other files or servers | No DTD and no external entities |
| Where somebody runs | Of a track only length, time and heart rate are kept |
| Keeping health data without consent | Every write asks for the consent; taking it back stops writes and hides results |
| Replayed or duplicated command | Idempotency key bound to user and request |
| Personal data in logs | No payloads logged; notes hide their text; database errors leave out row values |
