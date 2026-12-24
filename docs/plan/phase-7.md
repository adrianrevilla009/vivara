# Phase 7: Teleconsultation and chat

Exit gate: two browsers join a session in the local cluster; note permissions are
tested; chat survives reconnects.

Briefs: [`briefs/phase-7.md`](briefs/phase-7.md). Design:
[ADR 0015](../adr/0015-video-sessions-and-chat.md).

## Steps

- [x] Step 7.1: phase plan and ADR 0015
- [x] Step 7.2: video-sessions: offers, appointments, rooms, answers, notes; LiveKit component
- [x] Step 7.3: notification: messages about appointments
- [x] Step 7.4: web app: appointments, waiting room, video, notes
- [ ] Step 7.5: chat: conversations, messages, read marks, moderation; MongoDB component
- [ ] Step 7.6: web app: chat
- [ ] Step 7.7: end-to-end journeys and exit gate

## Left out on purpose

Recording, attachments and files in chat and notes (they need file storage with malware scanning), follow-up tasks,
approval of a booking by the professional, questionnaires with other than free text, broadcasts, summaries
written by a model. The feature catalog keeps them.
