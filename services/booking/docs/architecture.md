# Architecture note: booking

```mermaid
flowchart LR
  person -->|POST /v1/sessions/.../bookings| api[ClassController] --> uc[BookClasses]
  uc -->|one transaction, session row locked| db[(class_session, booking, outbox)]
  db -->|write-ahead log| debezium --> topic[[vivara.booking.booking.v1]]
  clock((every hour)) --> plan[PlanClasses] -->|four weeks ahead| db
  members[[vivara.tenant.membership.v1]] --> listener[MembershipListener] -->|cancels their places| db
```

- **One class changes one at a time.** The row of the session is locked first, then its
  bookings are read and the rules decide. That is why seats cannot be oversold and
  the first in line gets a free seat in the same transaction.
- **Two locks, one order**: changes of one person's bookings also wait for each other,
  so the limit on bookings at once holds across classes.
- **Sessions copy** name, place, zone and rules of their class. Changing a kind of
  class changes no session that people have booked.
- **Local times**: a weekly class keeps its time of day; the session holds the instant and the zone.
- **PostgreSQL refuses** two classes at once in one room or with one instructor (exclusion constraints).
- **Credits** ([ADR 0013](../../../docs/adr/0013-commerce.md)): a class that costs something is `PAYING`
  with its seat taken until billing answers, for two minutes at most. Then it is `BOOKED`, or
  `DECLINED` and the next in line gets the seat. A seat that is given back releases its credits.
- **Strikes** are counted from the bookings of the last 30 days, not kept in a counter.

## Threats

| Threat | Answer |
| --- | --- |
| Members see who else comes | Members get counts and their own booking only; names need `bookings:manage` |
| Somebody who left books with a token that still works | The newest word of the tenant service about a person is kept and asked |
| Classes of another tenant | Row-level security on every table; a foreign id is a 404 |
| Somebody else's booking cancelled | A booking of another person is a 404 without `bookings:manage` |
| Check-in codes guessed | A code is random, works for one class, and only staff can enter it |
| Text from staff breaks the calendar file | Escaped and folded as RFC 5545 asks |
| The scheduler reads all tenants | Its policy is for reading weekly classes only; it writes in the tenant's own transaction |
| Replayed or duplicated command | Idempotency key bound to person and request |
