# Phase 4 briefs

## Step 4.2: booking

Goal: people book a place in a class and staff run it.

Acceptance criteria:
1. Two hundred requests at once for one class never fill more seats than it has.
2. When somebody cancels, the first of the waitlist gets the seat.
3. Rules hold: booking window, free cancellation, most bookings at once, strikes
   for late cancellations and missed classes.
4. A weekly class keeps its local time across a clock change and skips closed days; one room or
   instructor never has two classes at a time.
5. Staff see the class list, check people in by code, add people, cancel a class.
6. A person sees only their own bookings; nobody sees another tenant's classes.
7. Bookings can be downloaded as an iCalendar file.

## Step 4.3: notification

Goal: people hear about their classes in time.

Acceptance criteria:
1. A booking is confirmed and reminded of; a cancelled one is not reminded of.
2. A person who moves up from the waitlist, or whose class is cancelled, hears at once.
3. Email and web push, in Spanish and English; preferences and quiet hours hold.
4. A failed delivery is tried again with growing pauses, then kept as failed; an
   operator can send it again.
5. A push address outside the known push services is refused.

## Step 4.4: alerts

Acceptance criteria:
1. An alert fires for a message in a dead-letter topic, a replication slot that nobody
   reads and a failed notification. The rules have tests (`promtool`).

## Step 4.5: web app

Acceptance criteria:
1. Book, cancel, wait and see one's code; staff plan classes, check in and cancel.
2. English and Spanish, no axe violations, phone first.

## Step 4.6: exit gate

Acceptance criteria:
1. On k3d a person books in the browser and the reminder arrives by email; with the
   mail server down it arrives after the server is back.
