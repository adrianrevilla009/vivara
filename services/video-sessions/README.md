# video-sessions

Clients and professionals make appointments, meet in a video room, and keep what was asked and said.

| Module | Holds |
| --- | --- |
| `domain` | `Offer` with its weekly hours and slots, `Appointment` and its states, pure Kotlin |
| `application` | `KeepOffers`, `BookAppointments`, `HoldSessions` (rooms and tickets), `KeepNotes`, and the ports |
| `adapters-in` | HTTP controllers, listeners for consents and members, the schedule |
| `adapters-out` | PostgreSQL, outbox, migrations and `LiveKitRooms` |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/video-sessions/v1.yaml`](../../contracts/openapi/video-sessions/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0015](../../docs/adr/0015-video-sessions-and-chat.md)
- Tests: `./mvnw verify -pl services/video-sessions/bootstrap -am` (needs Docker). The rooms are tested with a real LiveKit server.
