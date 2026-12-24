# notification

Tells people about their classes, by email and web push: bookings, moving up from a
waitlist, cancelled classes, appointments, reminders and unread messages in the chat.

| Module | Holds |
| --- | --- |
| `domain` | Messages, when they leave and when they are tried again, preferences, quiet hours, the words in both languages, pure Kotlin |
| `application` | `PlanMessages` (bookings become messages), `SendMessages`, `KeepContacts` (what people decide), `OperateMessages` (what failed), and the ports |
| `adapters-in` | HTTP controllers, listeners for bookings, appointments, conversations and memberships, the sending schedule |
| `adapters-out` | PostgreSQL, SMTP and web push with its encryption |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/notification/v1.yaml`](../../contracts/openapi/notification/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0012](../../docs/adr/0012-booking-and-notifications.md), [ADR 0015](../../docs/adr/0015-video-sessions-and-chat.md)
- Tests: `./mvnw verify -pl services/notification/bootstrap -am` (needs Docker). The mail server of
  `NotificationServiceTest` goes down and comes back; the encryption of web push is compared with
  the example of RFC 8291.
