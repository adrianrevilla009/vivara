# Phase 4: Booking and notifications

Exit gate: no overbooking in a concurrency test on one slot; waitlist promotion
works; reminders delivered with retries and dead-letter handling.

Briefs: [`briefs/phase-4.md`](briefs/phase-4.md). Design:
[ADR 0012](../adr/0012-booking-and-notifications.md).

## Steps

- [x] Step 4.1: phase plan and ADR 0012
- [x] Step 4.2: booking: places, class types, weekly classes, sessions, bookings, waitlist, check-in, calendar file
- [x] Step 4.3: notification: contacts, preferences, email, web push, reminders, retries
- [x] Step 4.4: alerts for dead letters, stuck outboxes and failed messages
- [x] Step 4.5: web app: timetable, my bookings, class list for staff, planning, notifications
- [x] Step 4.6: end-to-end journey and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| No overbooking in a concurrency test on one slot | `BookingServiceTest`: two hundred requests at once for one class fill exactly its seats, on a real PostgreSQL; runs in every `task gate` |
| Waitlist promotion works | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51323299829/job/158551729056), job "booking end to end": in two browsers the only seat goes to one person, and after the cancellation to the one who waited, who hears of it by mail |
| Reminders delivered with retries | Same run: the mail server is away when the reminder is due, the first attempt fails, a later one delivers it, once |
| Dead-letter handling | Same run: an event that nobody can read ends in the `-dlt` topic, and the number that the alert reads shows it. `tools/tests/alerts.yaml` proves the rule itself. After five attempts a message stays as failed, and an operator can send it again (`services/notification`) |

The first run of the journey failed: the check-in code came without the dash that the contract
promises. No other test had compared the two.

## Left out on purpose

From the plan's list for booking, these wait for a later phase: equipment, substitutes for an instructor, limits by level
or age, guests, people without a booking at the door, moving somebody to another class, a booking that repeats
every week, a QR code instead of the spoken one, one-to-one appointments (phase 7), renting rooms and
the reports.
