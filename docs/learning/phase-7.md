# Learning note: Phase 7, video sessions and chat

## What was built

- `video-sessions`: a client books a professional, both meet in a room of our own LiveKit server, and answers, notes and
  summaries each have their readers.
- `chat`: conversations in MongoDB, with read marks, groups, reports and a mail when messages wait.

## Concepts

- **Signalling and media are two things.** Browsers first agree on how to talk (a WebSocket, through the gateway), then send
  pictures and sound on another way (WebRTC, port 7881). When people see each other's names but no picture, the second way is broken.
- **A ticket instead of a login.** The video server knows no users. It believes a short text that our service signed: this
  person, this room, five minutes. Whoever holds the key could enter every room, so the key stays in the cluster.
- **The best lock is a room that is not there.** The room exists only while the session is open. There is no rule to
  forget about "too early" or "too late".
- **Let the database say no.** An exclusion constraint knows about overlapping times, and row-level security knows who reads a
  note. Both hold when two requests come at once, and when the code has a mistake.
- **A stream may break, a number may not.** Live connections always break: trains, sleep, releases. So the stream only says
  "look again", and the app asks "what came after 41?". That question gives the right answer after a second or a week.
- **Name what you send.** The app gives each message a key before it sends it. When the answer is lost, nobody knows if the
  message arrived. With the key, sending again is always right.
- **A token is a photograph.** It says who somebody was minutes ago. Whoever lost their role today still has it in the token,
  so the service compares it with the news it has heard, and the news wins.
- **Documents and tables.** MongoDB fits a chat: write once, read in order. What we had to build ourselves is what PostgreSQL gave
  us for nothing: one class that adds the tenant to each query, because nothing else would.
- **An outbox works with other databases too.** Debezium reads MongoDB's log as it reads the one of PostgreSQL. The
  row is written and deleted in one transaction, and the event still comes out.

## Try it locally

1. `task cluster:reset` if the cluster is older than phase 7, because of the video port.
2. `task stack:up -- video-sessions`, `task stack:up -- chat`, `task stack:up -- notification`, `task stack:up -- web`.
3. Sign in as two people in two browsers, and open "Appointments" and "Messages".
4. Write something, switch the network off in the developer tools, write more, and switch it on again.
5. `kubectl --context k3d-vivara -n vivara-chat delete pod -l app.kubernetes.io/name=chat`, and go on writing.
