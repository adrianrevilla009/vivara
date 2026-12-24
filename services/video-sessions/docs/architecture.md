# Architecture note: video-sessions

```mermaid
flowchart LR
  people -->|offer, book, cancel| book[BookAppointments] --> db[(offer, appointment, attendance)]
  professional -->|open, end| hold[HoldSessions] --> db
  hold -->|make and close a room| livekit[(LiveKit)]
  people -->|ask for a ticket| hold
  people <-->|video, with the ticket| livekit
  people -->|answers, notes| notes[KeepNotes] --> health[(answers, private_note, summary)]
  clock((every minute)) --> hold
  identity[[vivara.identity.user.v1]] --> db
  tenant[[vivara.tenant.membership.v1]] --> book
  db -->|write-ahead log| debezium --> out[[vivara.video-sessions.appointment.v1]]
```

- **Slots** are computed from the weekly hours in the professional's zone, without what both people have planned already.
  Hours that a clock change skips do not exist.
- **One at a time**: an exclusion constraint on `attendance` refuses a second appointment for either person, also when two
  requests arrive at once.
- **An appointment copies the offer** (title, questions, zone), so later changes do not touch it.
- **Opening** notes the room, makes it outside of any transaction, and then tells everybody. When LiveKit is
  away the appointment stays as it was. **Ending** always works; the schedule closes the room later if it has to.
- **The waiting room** is an answer without a ticket. The app asks again every few seconds.
- **Who leaves the tenant**, or loses the role, loses coming appointments and the offer.

## Threats

| Threat | Answer |
| --- | --- |
| A stranger joins a session | A ticket only for the two people, for one room and five minutes; ids of appointments open nothing |
| Somebody comes back after the end | The room is gone, and LiveKit makes none by itself |
| The key of LiveKit leaks | Made in the cluster as a secret, never sent or logged; its interface for rooms can be reached from this service only |
| A private note is shown to the client or a colleague | Row-level security names the only reader; the service answers 404 |
| Staff read health data out of curiosity | Only the professional of the appointment; every reading is in the audit trail |
| Writing without consent | The client's newest decision is asked in the same transaction |
| A client fills somebody's calendar | At most ten coming appointments; the exclusion constraint |
| Text in logs or events | Events hold ids, times and the title; texts are never logged |
