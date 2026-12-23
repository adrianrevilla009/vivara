# ADR 0012: Booking and notifications

- Status: accepted
- Date: 2026-12-23
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 4 brings classes with limited seats, waitlists and messages that have to arrive.
The plan fixes the services (`booking`, `notification`) and leaves open how a seat
is protected, how weekly classes become sessions, how a message finds its
reader, and what happens when it cannot be delivered.

## Decision

- **A session and its bookings change together.** The row of the session is locked first, so
  requests for one class wait for each other and the rules see every seat taken. No other
  counter of free seats exists.
- **Weekly classes become sessions four weeks ahead**, at once when the class is
  created and then every hour. A session copies name, place, zone and rules, so later
  changes touch no session that people have booked. An exclusion constraint keeps one
  room and one instructor from two classes at a time.
- **Times are local to the place.** A weekly class says 18:00 there; the session holds the
  instant and the zone. A time that a clock change skips moves on by the length of the gap.
- **The waitlist moves by itself**: whoever cancels makes room for the first in line, in the same
  transaction. A person who moves up can cancel for an hour without a penalty, even
  after the class's own deadline. Moving up less than an hour before the class and not coming
  is no strike.
- **Penalties are strikes**, not money: late cancellations and missed classes count for
  30 days, and at the tenant's limit new bookings are refused. Money comes in phase 5.
- **One event, `BookingChanged`**, carries the whole booking with a revision and what
  happened. It names a person by id only.
- **The notification service knows addresses from the person's own token**: the web app
  introduces the person after sign-in, and only a verified email is kept. No topic
  carries an address, and no service needs a credential for another's people.
- **Every message is a row** with its due time, a lease, the number of attempts and a state.
  A failed delivery is tried five times over about three hours, then it is `FAILED`: that is
  the dead letter, operators see it and send it again. Delivery is at least once.
- **Preferences are read when a message leaves**, not when it is planned. Quiet hours move a
  reminder to their end, unless the class would begin before.
- **Web push without a vendor library**: RFC 8291 and RFC 8292 with the JDK's own
  cryptography. The address of a subscription comes from the browser, so only the push services of
  the known browsers are called; anything else could point into the cluster.
- **Invitations stay in the tenant service.** Their link holds a secret that must not
  reach a table or a topic (ADR 0010), and the notification service would need both.
- **Work across tenants without an operator**: schedulers may read all tenants as `Actor.System`
  where the policy of a table allows it, and change rows in the transaction of their tenant.

## Alternatives considered

- Optimistic locking of the session: under load most requests for a popular class
  would fail and have to come again.
- A serial number per seat with a unique index: protects seats, but not the order of the waitlist.
- Calculating sessions from the weekly class when somebody looks: no row to lock, and
  every exception becomes a special case.
- Email addresses in events: easier, but personal data in topics that keep it.

## Consequences

Somebody who never opened the web app gets no message. A crash between sending and
noting it sends a message twice. Four weeks is the farthest anybody can book. The
hourly job has to run: if it stands still for days, new sessions are missing.
