# Architecture note: chat

```mermaid
flowchart LR
  people -->|write, with a key| converse[Converse] -->|one transaction| db[(conversation, message)]
  people -->|what came after number n| converse
  db -->|change stream| listen[Listen] -->|look at this conversation again| people
  tenant[[vivara.tenant.membership.v1]] --> know[KnowPeople] --> db
  clock((every 5 seconds)) --> tell[TellWhoWaits] -->|outbox| db
  db -->|log of the replica set| debezium --> out[[vivara.chat.conversation.v1]]
  people -->|report| moderate[Moderate] --> db
  administrators -->|hide or leave| moderate
```

- **Numbers without gaps.** A conversation counts its messages, and the count and the message are saved in one
  transaction. Two people who write at once get two numbers; the slower one tries again inside the service.
- **The same key is the same message**, so the app may send again after a lost answer.
- **The stream says where something changed, never what.** The app then asks for what came after its last number. A
  stream that breaks, or ends with the access token, loses nothing: the app looks at everything again when it is back.
- **Every pod hears of every change** through the change stream of MongoDB, so it does not matter which pod
  somebody is connected to.
- **Who joins a group later** sees what is written from then on. Who leaves sees and hears
  nothing any more, also with a token from before: what the tenant service said counts more than what a token says.
- **One message by mail** for all that waits: a minute after it was written, and again only after the person has read.
- **A hidden message** keeps its number and loses its text for everybody. The text stays in the database for
  complaints, until the erasure of phase 9.

## Threats

| Threat | Answer |
| --- | --- |
| Reading another tenant's messages | MongoDB has no row-level security: one class, `TenantDocuments`, adds the tenant to every query and tests try to get around it. Two others read across tenants, and a test of the architecture names them: the schedule finds the ids of conversations where somebody waits, and the change stream passes on ids to members of the same tenant |
| Reading a conversation as a stranger | Only members; for everybody else it is a 404 |
| Administrators read along | They see reported messages only, without the rest, and each reading is in the audit trail |
| A client writes to other clients | Pairs need somebody who is staff, also later; groups are begun by staff |
| Somebody floods others | At most 30 messages a minute and one mail until it is read |
| Streams use up the server | A few for each person, each at most ten minutes, on virtual threads |
| Whoever reported is harassed | Nobody is told who reported |
| Whoever moderates decides about themselves | They do not see reports about their own messages; another administrator has to decide |
| Text in logs, events or mails | None of them holds what was written. MongoDB does not log slow statements, because their values are in them |
| Debezium's password leaks | It opens the collection `outbox`, which is always empty, and nothing else |
