# training

Exercises, programs, workouts, records, workouts of the day with leaderboards, body figures, and files of health data
from phones and watches.

| Module | Holds |
| --- | --- |
| `domain` | Sets and what they are worth (records, progress), weeks in a row, programs, scores and ranking, HYROX, figures; pure Kotlin |
| `application` | `KeepWorkouts`, `ReadWorkouts`, `KeepExercises`, `KeepPrograms`, `GivePrograms`, `RunWods`, `KeepBenchmarks`, `ShowLeaderboards`, `KeepFigures`, `ImportHealth`, `FollowPeople`, and the ports |
| `adapters-in` | HTTP controllers, listeners for consents and memberships |
| `adapters-out` | PostgreSQL with row-level security, readers of Apple Health, FIT and GPX files, outbox |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/training/v1.yaml`](../../contracts/openapi/training/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0016](../../docs/adr/0016-training-and-health-files.md)
- Tests: `./mvnw verify -pl services/training/bootstrap -am` (needs Docker)
