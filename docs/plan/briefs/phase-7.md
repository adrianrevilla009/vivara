# Phase 7 briefs

## Step 7.2: video-sessions

Goal: a client books a professional, both meet in a video room, and what was said is written down.

Acceptance criteria:
1. Slots follow the weekly hours of the professional in their time zone, also across a clock change.
2. Two requests at once never give one professional, or one client, two appointments at the same time.
3. Nobody gets into a room before the professional opened it, after it ended, or without being one of its two people.
4. A ticket is for one person, one room and a few minutes; the key that signs it never leaves the service.
5. The private note is read by its professional only, the summary by the client once it is shared, the answers by
   both. Row-level security holds this without the application.
6. Answers and notes need the client's consent for health data, and reading them is logged.
7. When LiveKit is away, opening fails with a clear answer and nothing changes; ending works, and the room is closed later.
8. Who leaves the tenant loses coming appointments and the offer.

## Step 7.3: notification

Acceptance criteria:
1. Both people hear about a new and a cancelled appointment, except whoever did it themselves; both are reminded.
2. A cancelled appointment reminds nobody.

## Step 7.4: web app

Acceptance criteria:
1. Book, cancel, answer, wait, join, leave, come back, end, write and share on a phone and on a computer.
2. Camera and microphone are asked for only when joining, and joining works without them.
3. English and Spanish, no axe violations.

## Step 7.5: chat

Goal: people of a tenant write to each other and lose nothing when the connection breaks.

Acceptance criteria:
1. A message sent again after a lost answer is there once, in one order for everybody.
2. Whoever comes back gets everything since the last message they saw, and nothing twice.
3. Only members of a conversation read or write it, in their tenant only. Clients can write to staff, not to other clients.
4. Read marks only move forward.
5. A reported message is seen by who moderates, with nothing else of the conversation, and can be hidden.
6. A notification says that there is a message, not what it says, and one is enough until the person has read.

## Step 7.7: exit gate

Acceptance criteria:
1. On k3d two browsers see each other's video in one room, and leave and come back.
2. On k3d the chat goes on after the connection of a browser and the pod of the service were gone.
