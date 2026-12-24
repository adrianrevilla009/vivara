# ADR 0015: Video sessions and chat

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

Phase 7 lets a professional and a client meet on video and lets people of a tenant write to each other. The plan
fixes a self-hosted LiveKit server, a waiting room, tickets that live for a short time, notes with permissions, and MongoDB
for the chat. It leaves open who books what, how an appointment and a room belong together, who reads a note, and how a chat
survives a lost connection.

## Decision

### Appointments and video (`video-sessions`)

- **An appointment is not a class.** `booking` counts seats in a place; here two people share a time. Professionals offer
  weekly hours, clients take a free slot, and professionals book any free time for a client.
- **The database keeps people from being in two places.** Both people have a row with the period, and one exclusion
  constraint covers them.
- **The room exists only while the session is open.** The professional opens it (15 minutes before at the
  earliest), the service makes the room, and LiveKit never makes one by itself. A ticket therefore opens nothing before
  or after, and the waiting room is simply an appointment without a room yet.
- **A ticket** names one person and one room, lives for minutes and is signed in the service. The key never reaches a
  browser. LiveKit's own interface for rooms is not published by the gateway.
- **Rooms are noted before they are made.** What stays open after a crash, or while LiveKit is away, is closed by a schedule,
  one hour after the planned end at the latest.
- **Three kinds of text, three readers.** Answers are the client's and both read them. The private note is its
  author's alone. The summary is the client's once it is shared, and sharing cannot be taken back. Row-level
  security says this for each table by itself, so a mistake in the service shows nothing.
- **Writing health data needs the client's consent**, as in the diary. After a withdrawal nothing new is written.
- **LiveKit runs on the TCP port 7881** beside its signalling through the gateway. UDP is faster, but a port range through
  k3d, WSL2 and Docker breaks easily. A cloud would use UDP and TURN.

### Chat (`chat`)

- **MongoDB**, as planned: a message is a document that is written once and read in order. A replica set with one node gives
  transactions, change streams and a log for Debezium.
- **MongoDB has no row-level security.** Every request and event goes through one class that adds the tenant, and tests try
  to get around it. Only the schedule and the change stream read across tenants, for ids; a test lets no other class near.
- **The outbox for MongoDB lives in `chat`** until a second service needs it. Then it moves to `platform-outbox`.
- **A conversation numbers its messages.** The number is given in the transaction that writes the message, so all see one order.
- **The client names a message.** The same name again is the same message, so sending again after a lost answer is harmless.
- **Reading is asking "what came after number n".** A stream (server-sent events) brings new messages at once, and whoever
  comes back asks from the last number they have. Losing the connection costs time, never messages.
- **Clients write to staff**, and staff to anybody in the tenant. Reported messages go to who moderates, without the
  rest of the conversation.
- **A notification says that somebody wrote, not what**, and one is enough until it was read. It waits for the end of the
  quiet hours and leaves then, also when the person has read meanwhile: that is one mail too many, not one too few.

## Alternatives considered

- Appointments inside `booking`: the plan gives them their own context, and health data would live beside timetables.
- Letting LiveKit make rooms when somebody joins: a ticket would then open a room at any time, and the waiting room would be a
  rule of the web app only.
- Notes in `nutrition` or a service for documents: nothing else needs them, and their readers come from the appointment.
- WebSockets for the chat: writing is an ordinary request that needs keys and errors; only reading is live.
- PostgreSQL for the chat: it would do. MongoDB is planned for documents, and the chat is the best place to have it.

## Consequences

Whoever has a cluster from before needs `task cluster:reset`, because the video port is published when the cluster is made.
On a network that lets only port 443 out there is no video. Notes and answers of somebody who withdrew their consent
stay readable until the erasure of phase 9. Recording, files, and approval of bookings are not part of this.
