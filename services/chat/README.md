# chat

People of a tenant write to each other, in pairs and in groups, and nothing is lost when a connection is.

| Module | Holds |
| --- | --- |
| `domain` | `Conversation` with its members, numbers and read marks, and who is told that messages wait |
| `application` | `Converse`, `KeepGroups`, `KnowPeople`, `Listen`, `Moderate`, `TellWhoWaits`, and the ports |
| `adapters-in` | HTTP controllers, the stream of news, the listener for members, the schedule |
| `adapters-out` | MongoDB, the outbox and the change stream |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/chat/v1.yaml`](../../contracts/openapi/chat/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0015](../../docs/adr/0015-video-sessions-and-chat.md)
- Tests: `./mvnw verify -pl services/chat/bootstrap -am` (needs Docker). The adapters are tested with a real MongoDB.
