# booking

Classes and who comes to them: places and rooms, kinds of class with their rules,
weekly and single classes, bookings, waitlists, check-in and iCalendar files.

| Module | Holds |
| --- | --- |
| `domain` | A class with its bookings (`Roster`), booking rules, weekly classes and their dates, pure Kotlin |
| `application` | `BookClasses` (book, cancel, own bookings), `RunClasses` (class list, check-in, cancel a class), `KeepPlaces`, `PlanClasses`, and the ports |
| `adapters-in` | HTTP controllers, the calendar file, the listener for memberships and the hourly planning |
| `adapters-out` | PostgreSQL, outbox and migrations |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/booking/v1.yaml`](../../contracts/openapi/booking/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0012](../../docs/adr/0012-booking-and-notifications.md)
- Tests: `./mvnw verify -pl services/booking/bootstrap -am` (needs Docker). `BookingServiceTest`
  sends two hundred requests at once to one class.
