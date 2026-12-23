# photo-analysis

Says what may be on a photo of a meal or in a sentence about one. A model guesses, the person
checks, changes and confirms in the app, and what they changed is kept as feedback about the model.

| Module | Holds |
| --- | --- |
| `domain` | `Analysis` with its candidates, the `Verdict` of the person, the `Allowance` of a plan, pure Kotlin |
| `application` | `AskAboutFood` (questions, corrections, verdicts), `ReadFood` (the queue in front of the model), `FollowOthers`, and the ports |
| `adapters-in` | HTTP controller, listeners for consents and plans, the schedule |
| `adapters-out` | PostgreSQL, outbox, migrations, photos, `OllamaModel` and `ClaudeModel` |
| `bootstrap` | Spring wiring, configuration and the runnable application |

- API: [`contracts/openapi/photo-analysis/v1.yaml`](../../contracts/openapi/photo-analysis/v1.yaml)
- [Architecture note](docs/architecture.md), [event catalog](docs/events.md), [runbook](docs/runbook.md)
- Design: [ADR 0014](../../docs/adr/0014-food-from-photos-and-words.md); choosing a model:
  [runbook](../../docs/runbooks/food-model.md); prompts: [library](../../docs/prompts/README.md)
- How good the answers are: [evaluation](../../docs/evaluation/README.md) of the [set](evaluation/README.md)
- Tests: `./mvnw verify -pl services/photo-analysis/bootstrap -am` (needs Docker). No test asks a real model.
