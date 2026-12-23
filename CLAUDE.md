# CLAUDE.md: operating manual for Claude Code in Vivara

Vivara is a multi-tenant wellness and fitness SaaS (Kotlin, Spring Boot,
React, Kubernetes). Claude Code builds it in phases, inside automatic gates.
You do not remember earlier sessions: **this repository is your memory.**

## Every session

1. Read this file, then `docs/plan/state.md` (where we are, what is next).
2. Take the next step from the current phase checklist in `docs/plan/`.
3. Before you stop, update `docs/plan/state.md` (and `CHANGELOG.md` when a
   PR merged). Never end a session with state that exists only in your head.

## The loop for every step

1. Write a step brief from `docs/plan/step-brief-template.md` into
   `docs/plan/briefs/`.
2. Contracts first (`contracts/`), then failing tests that express the
   acceptance criteria, then the smallest change that passes.
3. `task gate` must pass locally (the pre-push hook runs it too).
4. Conventional Commit, branch, PR from the template, ~400 changed lines max
   (generated code excluded).
5. Wait for `pr-check` to go green, run the reviewer agents
   (`.claude/agents/`), fix findings, squash merge.
6. Update `state.md`, `CHANGELOG.md`, any ADR, and add a learning note.

## Claude Code configuration (`.claude/`)

- `settings.json`: allow and deny lists. Denied: `terraform apply`/`destroy`,
  force pushes, switching kubectl context, reading secret files.
- Hooks: `guard-bash.sh` blocks denied command patterns before they run,
  `format.sh` formats edited files, `gate-on-stop.sh` runs `task gate` before
  a session may finish with unmerged changes.
- Slash commands: `/plan-step`, `/implement-step`, `/gate`, `/adr`, `/phase-exit`.
- Reviewer agents: architecture, security, test, infra and docs reviewers.

## Commands

| Command | What it does |
| --- | --- |
| `task doctor` | Checks local tools against `tools/versions.env` |
| `task tools:install` | Installs repo tooling at pinned versions (no sudo) |
| `task tools:install:cluster` | Installs k3d, kubectl, helm, kubeconform, yq, promtool (pinned) |
| `task hooks` | Installs git hooks (lefthook) |
| `task gate` | Runs exactly the checks of `pr-check` |
| `task cluster:up` / `cluster:down` / `cluster:reset` | Creates, deletes or resets the local k3d cluster |
| `task stack:profile -- min` | Switches to a stack profile (`min`, `dev`, `full`) |
| `task stack:up -- <c>` / `stack:down -- <c>` / `stack:status` | Switches a component on or off, shows memory |
| `task stack:check` | Validates component manifests and renders every profile |
| `task scan` | Fails on fixable high or critical vulnerabilities in dependencies |
| `task iac:check` | Checks the Terraform code; runs on push when `infra/` changed (tools: `task tools:install:iac`) |
| `task service:new -- food-catalog` | Creates a service from the reference service |
| `task mutation` | Mutation tests (PIT); `nightly` runs them |
| `task build` | Builds and checks every Maven module (`./mvnw verify`) |
| `task web:check` | Lints, tests and builds the web app, and runs it in a browser |
| `task commit:check -- "feat: x"` | Validates a commit message or PR title |

Tool versions change only in `tools/versions.env`, in their own PR.

## Architecture rules (summary; details in `docs/plan/plan.md`)

- Microservices, one bounded context each; a new service only for a new
  bounded context (service budget in the plan).
- Hexagonal modules per service: `domain` (pure Kotlin, no framework) ←
  `application` (use cases, ports) ← `adapters-in` / `adapters-out` ←
  `bootstrap` (Spring wiring), in packages `domain`, `application`,
  `adapters.inbound`, `adapters.outbound`, `bootstrap`. Dependencies point
  inward only; ArchUnit tests from `platform-testing` enforce it (ADR 0004).
- DDD: small aggregates, typed ids and value objects (no raw strings or longs
  for ids, money, quantities), anti-corruption layers around external systems.
- CQRS without event sourcing by default. Commands take an idempotency key.
- Events through the transactional outbox and Debezium; consumers are
  idempotent (inbox table). Every table and event carries `tenant_id`.
- APIs are OpenAPI-first in `contracts/`, errors as `application/problem+json`,
  `/v1` in the path, cursor pagination, `Idempotency-Key` on writes.
- Instants in UTC with offset; display zones come from stored data, never
  from the token alone.
- Shared libraries (`libs/platform-*`) never mention a product concept and
  depend only on `platform-kernel` and third-party code.
- Root package and group id: `io.github.adrianrevilla009.vivara`.

## Kotlin conventions

- Prefer `val`, data classes, `@JvmInline value class` for ids and units,
  sealed interfaces for results and states, exhaustive `when`.
- No `!!`. Model absence with nullable types or sealed results.
- Extension functions for mapping between layers, kept in the adapter layer.
- Coroutines only where parallel fan-out helps (the BFF); services use Spring
  MVC on virtual threads.
- Persistence: Spring Data JDBC for aggregates, jOOQ or SQL for read models,
  Flyway migrations, no JPA.

## Tests

- Write tests first or together with code; every acceptance criterion has a
  test. JUnit 5, MockK, Kotest assertions, Testcontainers for real stores.
- Coverage: 85% lines in `domain` and `application`, 90% in shared libraries.
- Never skip, disable or weaken a test or gate to get green. Fix the cause.

## Autonomy

- Decide alone inside a step: names, structure within the rules, test design,
  refactoring, ADRs and step briefs (the owner delegated approval to Claude).
- Stop and ask the owner before: a technology not in the plan's stack,
  reversing an ADR, anything that costs money (cloud, paid APIs, larger
  runners), deleting or migrating existing data, relaxing a gate or guardrail,
  security-sensitive design choices.
- No placeholders: a TODO must reference a tracked GitHub issue.

## Never

- Commit secrets: the repository is public. Local secrets live in untracked
  files (see `.gitignore`), CI secrets in GitHub Actions secrets.
- Run `terraform apply` or `terraform destroy`, or point `kubectl` at a
  non-local context.
- Force push to `main`, rewrite shared history, or merge with red checks.
- Set `ANTHROPIC_API_KEY` or enable paid services, larger runners or extra
  usage.

## Usage budget

The owner shares a weekly Claude usage limit with other work. Keep steps
small, prefer medium effort, avoid broad exploration, and keep `state.md`
current so work resumes cleanly after a pause.
