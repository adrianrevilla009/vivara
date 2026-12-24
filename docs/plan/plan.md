# Platform Plan: multi-tenant wellness and fitness SaaS

21 dic 2026 · @Adrian

## Verdict

The plan is buildable on one machine and worth doing as a phased, AI-driven project; the real risks are scope and local resources, not technology.

- **Feasible locally.** On your 16 GB laptop, a k3d cluster inside WSL2 capped at 10 GB runs the always-on core (Envoy Gateway, Keycloak, PostgreSQL, Valkey, Mailpit) plus the service being built. Everything else (Kafka, observability, MongoDB, GitOps tooling) is switched on only when needed through stack profiles. The full stack would need about 28 to 32 GB (my estimate), so it is never run whole; an optional free Oracle Cloud ARM server (2 cores, 12 GB) adds a second environment.
- **The architecture is heavier than the product needs, by choice.** Microservices, hexagonal, DDD and CQRS are part of the learning goal. The plan limits the cost with a service generator, a service budget (a new service only for a new bounded context), CQRS without event sourcing by default, and events only where another service needs them.
- **Skeleton before features.** Phases 0 and 1 deliver no product feature. They deliver the template service, shared libraries, pipelines, quality gates, the local cluster and the Claude Code operating manual that every later step reuses.
- **Small, verifiable steps.** Each step has acceptance criteria, tests written first, automatic gates and a pull request, with a human checkpoint at the end of every phase.
- **Cloud without spending.** Terraform runs `fmt`, `validate`, `graph`, linting, policy scans and mock-provider tests, and never applies. A real `terraform plan` only needs an Azure login and creates nothing, so it is optional.
- **Three tools to defer.** Istio (Envoy Gateway plus Argo Rollouts cover canaries; add a mesh only if mTLS is needed), JFrog Artifactory and Xray (paid; GitHub Container Registry with Trivy and Cosign covers the need), and Confluent Platform (heavy; Apache Kafka in KRaft mode with one broker is enough locally).

## Decisions captured and assumptions

These decisions come from your brief and are treated as fixed unless an ADR (architecture decision record) changes them.

| Area | Decision |
| --- | --- |
| Backend | Kotlin on the JVM, Spring Boot, one Maven multi-module monorepo |
| Architecture | Microservices, hexagonal (ports and adapters), DDD, CQRS, a query service and an API-composition layer |
| Frontend | React with TypeScript |
| Data | PostgreSQL as the default store, MongoDB where documents fit, transactional outbox with CDC so no event is lost |
| Messaging | Apache Kafka (KRaft mode, one broker) through Strimzi |
| Gateway and identity | Envoy Gateway (Kubernetes Gateway API) with weighted canary routing, Keycloak for identity |
| Platform | Kubernetes with stack profiles that switch optional components on and off, Terraform for Azure (never applied), Argo CD, GitHub Actions |
| Security and quality | SonarQube Cloud (free for public repositories), Trivy, Cosign, Kyverno, unit to load testing |
| Observability | OpenTelemetry, Prometheus, Grafana, trace ids from the browser through the gateway |
| External services | Stripe (payments, test mode), a free local vision model for food photos, the Claude API only behind a disabled adapter |
| Runtime | Everything runs on your Windows computer inside WSL2, plus one optional free Oracle Cloud ARM server as a second environment |
| Method | Skeleton and guidelines first, then module by module, Claude Code working autonomously inside gates |

### How I read the terms in your brief

- “Cloak” is Keycloak for identity and single sign-on. Logs go to Loki through OpenTelemetry. You confirmed this reading.
- “Conch traffic” is Kong. Since 2025 Kong no longer ships free open-source builds, so the plan uses Envoy Gateway, a free CNCF gateway on the same Kubernetes Gateway API.
- “Trivi”, “Cosine” and “Kyberno” are Trivy, Cosign and Kyverno. “X-Ray” and “Artifactory” are the JFrog products, deferred because they are paid.
- “Version with a pattern for atomicity” is the transactional outbox pattern, with Debezium reading the outbox table (change data capture).
- “Resource aggregator” is API composition inside a backend-for-frontend; “query service” is a service that serves read models built from events.
- “Dynamo” is AWS. Since the target is Azure, the document store is MongoDB locally and Cosmos DB for MongoDB in Azure.

### Assumptions

- Spain first, so GDPR applies and health data is a special category. Spanish and English from the start.
- The product is B2B2C: companies (gyms, clinics, coaches) are tenants, their clients are users.
- Stripe runs in test mode. The Claude subscription covers Claude Code, not API calls from our app, so food photos go to a free local vision model, tests use mocks, and a Claude API adapter exists but stays disabled until API credits are bought.
- The repository is public, so standard GitHub-hosted runners are free and unlimited; larger runners are always billed and are never used. Heavy jobs still run only on pull requests that touch the affected service.

## Product lines, personas and tenancy

The platform is one multi-tenant core with six product lines that tenants switch on per plan.

| Product line | What it does | Main users |
| --- | --- | --- |
| Platform core | Accounts, tenants, roles, billing of tenants, notifications, audit, admin | Everyone |
| Nutrition | Food diary, macros and micros, barcode and photo logging, meal plans | Clients, nutritionists |
| Training | Workout plans, logging, progress tracking, benchmarks | Clients, coaches |
| Booking | Classes, resources, schedules, memberships, waitlists, check-in | Clients, instructors, front desk |
| Teleconsultation | Video sessions, chat, notes, appointments with a coach or nutritionist | Clients, professionals |
| Commerce | Subscriptions, packs, one-off payments, payouts, invoices | Tenants, clients |

### Tenancy and roles

- A **user** is a global identity (one login). A **membership** links a user to a tenant with a role, so one person can be a client of a gym and of a nutritionist at the same time.
- A **tenant** is a company or an independent professional. Its type (gym, clinic, solo coach) decides which defaults and modules it gets.
- Roles inside a tenant: **tenant admin** (manages the account), **staff** with sub-roles (coach, nutritionist, instructor, front desk), and **client**. Permissions are attached to roles and can be tuned per tenant.
- **Root** is the platform operator role. It is not a membership; it is a separate identity realm with its own audit trail and no access to client health data by default.
- **Entitlements** decide which modules and limits a tenant has (for example maximum clients, video minutes, number of locations), based on its subscription plan.
- Shared reference data (the food catalog, exercise library) is global and read-only for tenants; each tenant may add its own foods, exercises and plans on top.

## Feature catalog

This catalog lists every capability the platform can offer, grouped by domain. The tag on each heading (P2, P3 and so on) is the roadmap phase that delivers the group; features marked *later* are stretch items outside the phase.

### Identity and access (P2)

- Registration by email and password, magic link, and social login with Google (Apple sign-in needs a paid developer account, so it is excluded); email verification.
- Login, logout, refresh tokens, session list with remote revocation, device management.
- Multi-factor authentication (TOTP), password reset, account lockout, passkeys (*later*).
- Invitations: staff and clients join a tenant by invitation link or code.
- Profile: name, avatar, language, time zone, units (metric or imperial), notification preferences.
- Memberships: switch tenant context, leave a tenant, see which tenants hold your data.
- Role-based access with per-tenant permission sets, plus attribute rules (for example a coach sees only assigned clients).
- Root console realm with separate login, audit trail and no default access to client health data.
- Support impersonation with the client’s consent, time limit and full audit.
- Versioned consents: terms, privacy policy, health-data processing, marketing.
- Data-subject rights: export, rectification, erasure with retention rules; age gate for minors.
- Enterprise single sign-on with SAML or OIDC (*later*); API keys for tenant integrations.

### Tenant management (P2)

- Tenant onboarding wizard by tenant type (gym, clinic, solo professional).
- Branding: logo, colors, name; custom domain (*later*).
- Locations (multi-site), opening hours, holidays, legal and invoicing details.
- Staff management: invite, assign roles, deactivate, assign clients to staff.
- Client management as a light CRM: lifecycle states (lead, active, paused, churned), tags, notes, groups, CSV import and export.
- Tenant dashboard: active clients, usage against plan limits, recent activity.
- Entitlements and limits per plan; feature flags per tenant.
- Tenant suspension, closure and data deletion workflow.

### Subscriptions and payments (P5)

- **Platform billing (tenant pays the platform):** plan catalog, free trials, upgrades and downgrades with proration, usage-based add-ons (video minutes, AI photo scans), dunning for failed payments, invoices, VAT handling.
- **Client payments (client pays the tenant) with Stripe Connect:** recurring memberships, class packs and credits, drop-in payments, one-off products, coupons, referral discounts, trials, refunds and partial refunds, payment retries, payouts to the tenant, platform fee on each charge.
- Payment methods: card, SEPA direct debit, Apple Pay and Google Pay; saved methods and 3-D Secure.
- Membership lifecycle: freeze or pause, cancellation policies, contract terms, renewal reminders.
- Credits ledger: every grant, spend, expiry and refund of class credits is an immutable ledger entry.
- Receipts and invoices as PDF, financial reports, payout and reconciliation reports.
- Idempotent, replay-safe handling of Stripe webhooks; gift cards and multi-currency (*later*).

### Nutrition (P3, photo logging in P6)

- **Food catalog:** global foods (USDA, Open Food Facts, AESAN, BEDCA), tenant foods and personal foods; full-text and fuzzy search in Spanish and English; barcode lookup; per-100 g normalization; serving and unit conversion; allergens, ingredients, source and quality score; duplicate merging; moderation of user-submitted foods; change history.
- **Data loader:** scheduled ingestion jobs per source, validation, deduplication by barcode, provenance and licence tracking per record, delta updates, quarantine for bad records, attribution output.
- **Food diary:** log by grams, servings or units; configurable meals; quick-add calories and macros; copy a meal or a day; favorites and recents; templates; notes; water; supplements; edit and delete; offline entry with later sync; correct handling of days across time zones.
- **Recipes and dishes:** build from ingredients, per-portion nutrition computed, scaling, sharing inside a tenant.
- **Calculations:** energy, protein, carbohydrate, fat, fiber, sugar, saturated fat, salt, vitamins and minerals; daily, weekly and monthly totals; personal targets; share of reference intakes by age and sex; adherence; net energy with exercise; BMR and TDEE estimators; macro-split presets.
- **Barcode scanning** from the camera, manual product creation when a code is unknown, and label photo reading (OCR with Tesseract) to fill a new product.
- **Photo logging (P6):** a photo goes to a local open vision model (the Claude API adapter exists but is off), which returns candidate foods with estimated grams and a confidence; the user confirms or edits; corrections are stored as feedback; quotas per plan and a response cache control cost.
- **Meal plans:** professionals build weekly plans and templates, assign them to clients, generate shopping lists, offer substitutions, and track compliance.
- **Dietary profile:** allergies, intolerances, diets, preferences; medical flags only with explicit consent.
- **Professional review:** a nutritionist dashboard of assigned clients, comments on diary entries, flags for missed logging.
- Reports and export (PDF, CSV), logging reminders, and supermarket price links (*later*, subject to legal review).

### Training and progress (P8)

- Exercise library (global and tenant), with media, muscle groups and equipment.
- Workout templates and multi-week programs, assignable to clients or groups.
- Workout logging: sets, reps, load, RPE, time, distance; timers for AMRAP, EMOM and interval formats.
- CrossFit and HYROX support: workout of the day published by the tenant, benchmark workouts, personal records, per-class results, opt-in leaderboards, HYROX station and race-simulation logging.
- Body metrics: weight, body fat, measurements, progress photos with strict privacy; goals; streaks, achievements and challenges.
- Health-data import by file upload (Apple Health export, FIT and GPX files): steps, sleep, heart rate, workouts. Direct sync with Apple Health and Health Connect needs a native app and paid developer accounts, so it is excluded.
- Calendar view that combines bookings, workouts, meals and appointments.

### Booking (P4)

- **Resources:** locations, rooms, areas, equipment and instructors, each with capacity and availability.
- **Session types:** CrossFit, HYROX, open gym, personal training, group classes; each with duration, capacity, level and the membership or credits it needs.
- **Schedules:** weekly recurring templates, exceptions, holidays, one-off sessions, multi-location, time zones, instructor assignment and substitutes.
- **Booking rules:** booking window, cancellation window, late-cancel and no-show penalties, maximum concurrent bookings, waitlist with automatic promotion, level and age restrictions, guest passes.
- **Client flows:** browse the calendar, book and cancel, join a waitlist, recurring bookings, QR or code check-in, attendance history, calendar export (iCal), reminders.
- **Staff flows:** class roster, mark attendance, add walk-ins, move people between sessions, cancel a session with automatic notification and credit refund.
- **One-to-one appointments:** availability slots for coaches and nutritionists, buffers, approval, intake forms; shared with teleconsultation.
- **Space rental:** hourly bookings of courts or rooms with price rules (*later*); workshops and ticketed events (*later*); door and access-control integration (*later*).
- **Reports:** occupancy, popular classes, no-show rate, retention, revenue per session.

### Teleconsultation, chat and notifications (P7, notifications basics in P4)

- Video sessions on WebRTC through a self-hosted LiveKit server: waiting room, screen sharing, in-room chat, short-lived join tokens, mobile browser support, optional recording with consent (*later*).
- Session notes: private notes for the professional, a shareable summary for the client, attachments, follow-up tasks, intake and check-in questionnaires.
- Chat: one-to-one and group per tenant, attachments, read receipts, moderation tools.
- Notifications: email and web push (mobile push and SMS are paid or need paid developer accounts, so they are excluded); versioned templates in several languages; user preferences and quiet hours; delivery tracking, retries and a dead-letter queue.
- Announcements and broadcasts to tenant clients, optionally by segment.
- AI assistance (P6 and later): natural-language food logging (“two eggs and toast”), meal-plan drafts, summaries of session notes with consent. These carry guardrails: no medical advice, a human reviews anything sent to a client, personal data minimized in prompts.

### Platform-wide capabilities (P1, P2 and P9)

- Root and tenant admin consoles: tenant list, plan catalog, feature flags, usage, loader runs, moderation queue, audit search.
- Immutable audit log of who did what and when, with a separate access log for health data.
- Media storage with signed URLs, image processing and malware scanning.
- Internationalization (Spanish and English first), time zones (see Time zones and locale), units and currencies (euro first).
- Public API and webhooks for tenants with per-tenant rate limits and an OpenAPI description.
- Reporting and analytics: event stream into an analytics store, tenant dashboards, product analytics with consent.
- Global search across foods, exercises, clients and sessions.
- Backups, restore drills, retention policies and GDPR tooling.
- Accessibility (WCAG 2.2 AA), responsive progressive web app with offline diary; a React Native mobile app sharing code (*later*).
- Support tooling: in-app feedback, help links and a status page.

## Architecture principles

Every service owns its data and exposes behavior only through ports; everything that touches a framework, a database or the network is an adapter that can be swapped.

### Service shape (hexagonal)

Each service is a set of Maven modules with a one-way dependency rule, enforced by the Maven Enforcer plugin and by architecture tests (Konsist or ArchUnit) that fail the build:

- `domain`: pure Kotlin, no framework; aggregates, value objects, domain events, domain services.
- `application`: use cases, command and query handlers, and the ports (interfaces) they need.
- `adapters-in`: REST controllers, event consumers, schedulers.
- `adapters-out`: persistence, messaging, HTTP clients to other services and to Stripe, the vision API and the LLM.
- `bootstrap`: Spring wiring, configuration, health checks.

Packages mirror the modules under `<group>.<service>`: `domain`, `application`, `adapters.inbound`, `adapters.outbound` and `bootstrap` (`in` is a Kotlin keyword, hence `inbound`). Code outside these packages fails the architecture tests (ADR 0004).

### Domain-driven design

- One bounded context per service, documented in a context map and a glossary of the ubiquitous language kept in the repository.
- Small aggregates that protect their own invariants; strongly typed ids and value objects (no raw strings or longs for ids, money or quantities).
- Anti-corruption layers around every external system, so Stripe or an LLM vendor never leaks into the domain.

### CQRS

- **Commands** change state through an aggregate, require an idempotency key and return only a minimal result.
- **Queries** read from models shaped for the screen. Inside a service the read model starts as separate tables or views in the same database.
- **Query service:** screens that need data from several contexts (a client dashboard, a tenant report) read denormalized views built from events and stored in MongoDB or PostgreSQL.
- **No event sourcing by default.** It is reserved for places where history is the product, such as the credits ledger. Each use needs an ADR.

### API composition

A backend-for-frontend (BFF) assembles responses for the web app by calling several services in parallel. The BFF holds no business rules and no database. Heavy or cross-context reads go to the query service instead.

### Events and consistency

- **Transactional outbox:** a state change and its event are written in one database transaction. Debezium reads the outbox table and publishes to the broker, so an event is never lost and never published without its state change.
- **Idempotent consumers:** delivery is at least once; each consumer records processed event ids (an inbox table) and ignores duplicates. Ordering is guaranteed per aggregate key.
- **Event contracts:** schemas live in the `contracts` module, are registered in a schema registry, and must stay backward compatible; breaking changes need a new event version.
- **Failure handling:** retry topics with backoff, dead-letter topics, an operator tool to replay.
- **Sagas:** booking with payment is an orchestrated saga (reserve seat, debit credit or charge, confirm, compensate on failure); simple fan-out such as notifications uses choreography. Saga state is persisted and has timeouts.
- **Synchronous calls** between services are kept to a minimum and always use timeouts, retries with jitter, circuit breakers and bulkheads.
- Services stored in MongoDB use the same pattern with an outbox collection written in the same multi-document transaction.

### Multitenancy

Every table and every event carries `tenant_id`. PostgreSQL row-level security is a second line of defense behind application checks. The tenant context comes from the access token, travels in headers and in the coroutine context, and per-tenant rate limits apply at the gateway. Only the root role may query across tenants, and each such query is audited.

### Security model

Tokens are validated at the gateway and again inside each service. Services call each other with client credentials. Secrets come from an external secret store, never from images or Git. Health data is classified, encrypted at field level where needed, and every read of it is logged.

### API conventions

OpenAPI-first REST with the specification stored in `contracts`; errors as `application/problem+json` (RFC 9457); cursor pagination; an `Idempotency-Key` header on writes; optimistic locking with ETags; major version in the path (`/v1`); W3C `traceparent` propagated on every call.

### Time zones and locale

- All instants are stored and sent in UTC (ISO 8601 with an offset); the API never returns a local time without its offset.
- Each tenant has a default time zone (IANA name, for example Europe/Madrid) and locale, each location has its own time zone, and each user may set a personal time zone and language.
- Scheduled things (a class, an appointment) are shown in the time zone of their location, with the viewer’s local time as a second label, so a class at 18:00 means 18:00 at that site for everyone.
- Personal things (diary, weight, workouts) are shown in the user’s time zone. A diary entry stores its local date when it is logged, so days stay correct after travel or a zone change.
- The access token carries `tid` (active tenant), `tz` and `locale` as hints: the user’s own setting if there is one, otherwise the tenant default. They only set defaults for display. Services apply rules from stored data (the location or the entry), never from the token alone, and switching tenant issues a new token.
- Reminders and quiet hours use the recipient’s time zone. Prices are in euros first, with one billing currency per tenant.

## Service map and bounded contexts

*Diagram: Requests enter through Envoy Gateway; services share state only through events (service map · 14 services, gateway, BFF, query service, event backbone)*

React web app (PWA)\
sign in\
Keycloak (identity provider)\
Envoy Gateway: routing, rate limits, canary weights, trace headers\
bff-web · composes screens, holds no business rules\
query-service · read models built from events\
REST calls\
Platform · identity · tenant · audit · notification · integration\
Nutrition · food-catalog · data-loader · nutrition · photo-analysis\
Booking and billing · booking · billing\
Care and training · video-sessions · chat · training\
Kafka: events flow through the transactional outbox and Debezium\
Data stores, each owned by one service · PostgreSQL · MongoDB · Valkey · SeaweedFS

Each service owns a PostgreSQL schema or a MongoDB collection and publishes events through its outbox; the query service builds read models from those events. Calls to Stripe, the vision API and the Claude API sit behind adapters inside `billing` and `photo-analysis`, and LiveKit sits behind `video-sessions`.

| Service | Owns | Store | Main events |
| --- | --- | --- | --- |
| `identity` | Users, login links to Keycloak, session metadata, consents | PostgreSQL | `UserRegistered`, `ConsentGranted` |
| `tenant` | Tenants, memberships, roles, entitlements | PostgreSQL | `TenantCreated`, `MembershipChanged`, `EntitlementsChanged` |
| `audit` | Immutable audit and health-data access log | PostgreSQL, append only | Consumes only |
| `notification` | Templates, preferences, delivery log | PostgreSQL | `NotificationSent`, `NotificationFailed` |
| `food-catalog` | Foods, units, sources, provenance | PostgreSQL with search | `FoodPublished`, `FoodUpdated` |
| `data-loader` | Ingestion jobs, staging area, quarantine | PostgreSQL | `LoadCompleted` |
| `nutrition` | Diary entries, recipes, targets, meal plans | PostgreSQL | `MealLogged`, `TargetChanged` |
| `photo-analysis` | Analysis requests, feedback, quotas | PostgreSQL | `FoodAnalyzed`, `AnalysisCorrected` |
| `booking` | Resources, schedules, sessions, bookings, waitlists | PostgreSQL | `BookingConfirmed`, `BookingCancelled`, `WaitlistPromoted` |
| `billing` | Plans, subscriptions, credits ledger, invoices | PostgreSQL | `PaymentSucceeded`, `CreditsGranted`, `SubscriptionChanged` |
| `video-sessions` | Appointments, rooms, session notes | PostgreSQL | `SessionStarted`, `SessionEnded` |
| `chat` | Conversations and messages | MongoDB | `MessagesWaiting` |
| `training` | Exercises, programs, workouts, records, body metrics | PostgreSQL | `WorkoutLogged`, `RecordSet` |
| `integration` | Keys of programs, webhooks and their deliveries | PostgreSQL | None |
| `bff-web` | Nothing; composition only | None | None |
| `query-service` | Read models for dashboards and reports | MongoDB | None |

The service budget keeps the start small: phases 1 to 3 create only `identity`, `tenant`, `audit`, `food-catalog`, `data-loader`, `nutrition`, `bff-web` and `query-service`; every other service is created when its phase begins.

## Technology stack

Every row has a local runtime for development and an Azure target that exists only as Terraform code. Versions are pinned when the skeleton is built, not now.

| Layer | Choice and reason | Azure target (Terraform only) |
| --- | --- | --- |
| Language | Kotlin on JDK 21 (LTS); Kotlin is the learning goal and works well with Spring | n/a |
| Service framework | Spring Boot with Spring MVC on virtual threads (simple, JDBC-friendly); coroutines only where parallel fan-out helps, as in the BFF | AKS |
| Build | Maven (with the Maven Wrapper and mvnd for speed): one multi-module build, a parent POM and a bill of materials (BOM) for versions, kotlin-maven-plugin with the Spring plugin; chosen because you already know Maven | n/a |
| Persistence code | Spring Data JDBC for aggregates, jOOQ or plain SQL for read models, Flyway migrations; no JPA (decided in an ADR) | n/a |
| Frontend | React and TypeScript on Vite; shadcn/ui with Tailwind CSS, TanStack Table, TanStack Query, React Router, React Hook Form with Zod, i18next; generated API client from OpenAPI; PWA | Static Web Apps or Blob with CDN |
| API gateway | Envoy Gateway (open source, CNCF) through the Kubernetes Gateway API: weighted routes for canaries, JWT validation, rate limits (Valkey-backed for global limits) and OpenTelemetry tracing | Envoy Gateway on AKS |
| Identity | Keycloak: a realm for clients and staff, a separate realm for root; tenant memberships added to tokens by a mapper | Keycloak on AKS |
| Relational data | PostgreSQL through the CloudNativePG operator; one schema or database per service | Azure Database for PostgreSQL Flexible Server |
| Document data | MongoDB for read models and flexible documents | Cosmos DB for MongoDB |
| Cache | Valkey (open-source, Redis-compatible) for rate limits, idempotency keys and short-lived caches | Azure Managed Redis (check current naming) |
| Events | Apache Kafka in KRaft mode (one broker, 512 MB heap) through Strimzi; Debezium on Kafka Connect for the outbox; Apicurio schema registry with Avro or Protobuf | Event Hubs (Kafka API) or Strimzi on AKS |
| Search | PostgreSQL full-text and trigram search first; OpenSearch only if food search outgrows it | Azure AI Search or OpenSearch on AKS |
| Files | SeaweedFS (S3-compatible, Apache 2.0); MinIO’s community edition is no longer maintained | Blob Storage |
| Video | LiveKit, self-hosted | LiveKit on AKS |
| Email in dev | Mailpit | Azure Communication Services |
| Secrets | Untracked local secret files and GitHub Actions secrets, turned into Kubernetes Secrets by a Taskfile command; nothing sensitive is committed because the repository is public (External Secrets Operator and Vault are deferred; OpenBao replaces Vault if ever needed) | Key Vault |
| Configuration | Kubernetes ConfigMaps and Secrets delivered by Argo CD plus a typed configuration library; no separate Spring Cloud Config server | App Configuration optional |
| Payments | Stripe (test mode), Stripe Connect, Stripe CLI for local webhooks | n/a |
| AI | A local open vision model through Ollama for food photos (an optional component, run on its own); the Claude API adapter is built but disabled, because a Claude subscription does not include API access; every model sits behind a port with a mock for tests and a spend cap | n/a |
| Observability | OpenTelemetry (Java agent and web SDK), Collector, Prometheus, Grafana, Tempo for traces, Loki for logs, Alertmanager | Managed Grafana and Prometheus optional |
| CI and delivery | GitHub Actions, Argo CD with app-of-apps, Argo Rollouts for canaries, Renovate | n/a |
| Code quality | ktlint and detekt (community Maven plugins or command-line calls, verified in phase 0), JaCoCo for coverage, SonarQube Cloud (free OSS plan) | n/a |
| Supply chain | Trivy (images, filesystem, Terraform), Syft SBOMs, Cosign signing, Kyverno admission policies, Gitleaks | Azure Policy optional |
| Testing | JUnit 5, MockK, Kotest assertions, Testcontainers, WireMock, Pact, ArchUnit (ADR 0004), PIT, Schemathesis, k6, Playwright, Vitest | n/a |
| Local runtime | WSL2 with Ubuntu, Docker Engine inside WSL2 (Docker Desktop is avoided to stay free of licence limits), k3d, Tilt for the inner loop, Helm and Kustomize, Taskfile, mkcert | n/a |
| Infrastructure as code | Terraform (OpenTofu is a drop-in alternative), tflint, Trivy config scan, terraform-docs | n/a |

### Points to verify when building the skeleton

- Gateway: Kong stopped publishing free open-source builds with version 3.10 and removed its free mode, so Envoy Gateway is the final choice. It validates JWTs through a SecurityPolicy and services validate tokens again. Argo Rollouts drives canaries through the Gateway API traffic-router plugin, which phase 1 verifies and records in an ADR.
- Static analysis runs in SonarQube Cloud, which is free for public repositories; its open-source plan expects an OSI-approved licence, so the repository carries the MIT licence. Nothing is hosted locally, and the free plan lasts as long as the repository stays public.
- Keycloak 26 has an Organizations feature; whether it replaces our own membership mapper is decided in an ADR before the identity service is built.

Maven tooling: ktlint, detekt and PIT have Maven integrations of varying maturity, so phase 0 picks the working option for each (a community plugin, or a command-line call from the build) and records it in an ADR. A multi-module Maven build is slower than an incremental Gradle build, so CI builds only the affected modules and developers use mvnd.

### Free-only audit

Every component was checked for paid tiers and licence traps. The last column is the final choice.

| Component | Problem | Final choice |
| --- | --- | --- |
| Kong Gateway | Free mode removed and no prebuilt open-source images since version 3.10 ([Kong forum](https://discuss.konghq.com/t/is-opensource-support-for-kong-ceased/13529)) | Envoy Gateway |
| MinIO | Community edition in maintenance mode, no official images ([InfoQ](https://www.infoq.com/news/2025/12/minio-s3-api-alternatives)) | SeaweedFS (Apache 2.0) |
| SonarQube Community Build | 2 to 3 GB of RAM and unreachable from GitHub runners | SonarQube Cloud, free for public repositories ([Sonar](https://www.sonarsource.com/plans-and-pricing/sonarqube-cloud/)) |
| GitHub larger runners | Always billed, even on public repositories ([GitHub docs](https://docs.github.com/en/billing/concepts/product-billing/github-actions)) | Standard runners only |
| Gemini API free tier | Usage restrictions in the EEA, and free-tier prompts may be used to improve Google products ([Google pricing](https://ai.google.dev/gemini-api/docs/pricing)) | Not used, because food photos are health-related data |
| Claude API | A paid Claude subscription does not include API access ([Anthropic support](https://support.claude.com/en/articles/9876003)) | Adapter built but disabled until credits exist |
| Food-recognition APIs (FatSecret, Edamam) | Paid | Local open vision model through Ollama |
| Redis | The licence has changed more than once | Valkey |
| Vault | Source-available licence since 2023 | Deferred; OpenBao if ever needed |
| Docker Desktop | Licence limits for larger companies | Docker Engine inside WSL2 |
| PactFlow | Paid hosted broker | Pact files stored in the repository |
| FullCalendar Scheduler, MUI X Pro | Paid premium parts | shadcn/ui calendar plus a custom week grid |
| iText (PDF) | AGPL or commercial licence | Apache PDFBox or OpenPDF for receipts and reports |
| Apple sign-in, mobile push, Apple Health sync | Need a paid Apple developer account | Google login, web push, file import |
| SMS | Per-message cost | Excluded |
| LiveKit Cloud, Grafana Cloud k6 | Paid hosting | Self-hosted LiveKit, local k6 |
| MongoDB | Source-available (SSPL) licence, free to self-host | Community server locally; Cosmos DB for MongoDB exists only as Terraform code |
| Terraform | Source-available licence, free for this use | Terraform; OpenTofu is the open-source drop-in |

Rows with links come from pages found in web search in December 2026. The other rows rest on my own knowledge and are rechecked in phase 0.

### Frontend kit

The web app uses one open-source kit, so the first screens need no design work.

| Need | Choice | Why |
| --- | --- | --- |
| Components | shadcn/ui (copied into the repository) with Tailwind CSS | MIT licence, no paid tier, full control of the code |
| Console starting point | [satnaing/shadcn-admin](https://www.github.com/satnaing/shadcn-admin): Vite, React, TypeScript, ESLint and Prettier on shadcn/ui | Free MIT template for the tenant and root consoles |
| Tables and forms | TanStack Table, React Hook Form with Zod | Free |
| Charts | shadcn charts (Recharts) | Free |
| Calendar | shadcn calendar plus a custom week grid | FullCalendar’s scheduler plugins are paid |
| Client app | The same components in a mobile-first PWA shell; no React Native | One codebase |
| Icons and fonts | Tabler icons and system fonts | Free |

MUI was rejected because its advanced data grid and scheduler tiers are paid, to my knowledge.

The first screens you will see are login and register, the tenant switcher, the tenant dashboard with usage against plan limits, the staff and client lists, the invitation journey and the root console. The nutrition screens (food search and the diary) follow in phase 3. Before the web shell is built, its step brief includes screenshots of the template adapted to our layout, for your approval.

## Shared libraries

Shared libraries hold everything that is not specific to wellness, so they can be reused by every service now and by other projects later. Each is a Maven module with a framework-free core and an optional Spring Boot starter that auto-configures it.

| Library | Responsibility |
| --- | --- |
| `platform-kernel` | Result types, clock abstraction, UUIDv7 ids, money and quantity value objects, pagination types, actor and tenant context types |
| `platform-errors` | Error taxonomy and code catalog, mapping from exceptions to `problem+json` |
| `platform-logging` | Structured JSON logs, MDC fields (trace id, tenant, user), personal-data redaction |
| `platform-observability` | OpenTelemetry setup, metric naming conventions, health and readiness probes, trace propagation |
| `platform-http-client` | Base for typed clients: timeouts, retries with jitter, circuit breaker, header propagation, client-credentials tokens, test doubles |
| `platform-security` | Resource-server setup, roles and permissions model, tenant filter, method security, service-to-service authentication |
| `platform-contracts` | OpenAPI specifications, event schemas, generated Kotlin types, Pact helpers and the compatibility rules |
| `platform-config` | Typed and validated configuration, profile conventions, feature-flag client |
| `platform-secrets` | Secret provider interface with file, environment and Key Vault adapters (Vault or OpenBao later), reload on rotation |
| `platform-messaging` | Event envelope (event id, tenant, correlation, causation), producer and consumer abstractions, retry and dead-letter policies |
| `platform-outbox` | Outbox writer and inbox deduplication for PostgreSQL (the one for MongoDB is in `chat`, ADR 0015), relay conventions for Debezium |
| `platform-persistence` | Transaction helpers, Flyway conventions, row-level-security session setting, optimistic locking, repository bases |
| `platform-cqrs` | Command and query buses, handler registration, validation and idempotency middleware |
| `platform-multitenancy` | Tenant resolution, tenant-scoped data access and caching, entitlement checks |
| `platform-idempotency` | Idempotency-key store on Valkey or PostgreSQL |
| `platform-privacy` | Export and erasure of what a service holds about a person |
| `platform-audit` | Audit event model and writer |
| `platform-i18n` | Message bundles and locale resolution |
| `platform-testing` | Testcontainers bases, test token issuer, Kafka harness, object builders, frozen time, ArchUnit architecture rules (ADR 0004), contract-test helpers |
| `platform-parent and platform-bom` | Parent POM and bill of materials with plugin configuration and pinned versions for services, libraries, quality gates, container images and OpenAPI code generation |
| `service-template` | Generator that creates a new service with every convention already wired |
| `@platform/ui`, `/api-client`, `/auth`, `/telemetry`, `/i18n`, `/config` | Frontend packages: design-system components, generated API client, OIDC login with PKCE, OpenTelemetry web setup with trace headers, translations, runtime config |

### Rules for shared code

- A library never mentions nutrition, booking or any other product concept.
- Libraries depend only on `platform-kernel` and third-party code; cycles are forbidden and checked by a build rule.
- The public API of each library is explicit and guarded by a binary-compatibility check.
- Each library follows semantic versioning and is published to GitHub Packages; inside the monorepo, services build against the sources in the same Maven reactor, and in releases they pin library versions in the BOM.
- Shared libraries carry a higher quality bar than services (see the quality section) and their own README with usage examples.
- Nothing is hard-coded to an organization name; the root package and group id are fixed: the root package is io.github.adrianrevilla009.vivara.

## Monorepo layout and conventions

One repository holds code, contracts, deployment and documentation, so a change that crosses them lands in one pull request.

```text
/
├─ CLAUDE.md                 root operating manual for Claude Code
├─ .claude/                  settings, hooks, skills, subagents, slash commands
├─ .github/                  workflows, PR template, CODEOWNERS
├─ docs/
│  ├─ plan/                  this plan and per-phase checklists
│  ├─ adr/                   architecture decision records
│  ├─ architecture/          context map, C4 diagrams, glossary
│  ├─ runbooks/              operations procedures
│  └─ prompts/               reusable prompt templates
├─ parent/                   Maven parent POM and BOM
├─ libs/                     shared Kotlin libraries (platform-*)
├─ contracts/                OpenAPI and event schemas, single source of truth
├─ services/                 one folder per service (domain, application,
│                            adapters-in, adapters-out, bootstrap)
├─ web/                      React apps and shared frontend packages
├─ deploy/                   Helm charts, Argo CD apps, Kyverno policies,
│                            local cluster config and Tilt profiles
├─ infra/terraform/          Azure modules and environments (never applied)
├─ tests/                    end-to-end (Playwright), load (k6), contract setup
└─ tools/                    generators, scripts, Taskfile
```

### Conventions

- **Branching:** trunk-based. Short-lived branches, one pull request per step, squash merge to `main` only when every gate is green.
- **Commits:** Conventional Commits, checked by a hook; the service or library name is the scope.
- **Decisions:** every significant choice is an ADR in `docs/adr`, numbered, with context, decision, alternatives and consequences. Claude proposes ADRs; you approve them.
- **Contracts first:** an API or event change starts in `contracts/`, with generated code and contract tests, before any implementation.
- **Naming:** services are nouns of the business capability (`booking`, `billing`); packages follow `<group>.<service>.<layer>`; events are past-tense (`BookingConfirmed`); commands are imperative (`ConfirmBooking`).
- **Ownership:** CODEOWNERS maps each folder to a reviewer role; Claude subagents act as reviewers for architecture, security and tests.
- **Documentation as code:** each service has a README, an architecture note, an event catalog and a runbook, and the build fails if they are missing.
- **Definition of done** is in the quality section and is the same for every step.

## Quality strategy and gates

Nothing merges unless every gate is green, and gates are the same locally and in CI, so Claude can run them before pushing.

### Test levels

| Level | What it proves | Tools | When it runs |
| --- | --- | --- | --- |
| Unit | Domain rules and use cases, no I/O | JUnit 5, MockK, Kotest | Every commit and pull request |
| Architecture | Hexagonal dependency rule, naming, no cycles, no framework in `domain` | ArchUnit (ADR 0004) | Every pull request |
| Component and integration | One service with real PostgreSQL, MongoDB, Kafka and Valkey | Spring Boot tests, Testcontainers, WireMock | Every pull request that touches the service |
| Contract | HTTP consumers and providers agree; event schemas stay compatible | Pact with pact files stored in the repository (no paid broker), schema-registry compatibility check, Spectral for OpenAPI | Every pull request that touches `contracts/` or a client |
| API conformance | Running API matches its OpenAPI document under generated inputs | Schemathesis | Nightly and on release |
| Mutation | Tests actually catch changes in domain code | PIT | Nightly, on domain and application modules |
| End to end | Critical user journeys through gateway, services and browser | Playwright against the local cluster | Smoke on pull request, full run nightly |
| Load | Latency and error budgets under traffic | k6 | On demand and before each phase exit, for booking, diary reads and food search |
| Resilience | No event is lost when a broker, database or pod fails | Fault injection scripts, later Chaos Mesh | Before each phase exit |
| Frontend | Components, accessibility, key flows | Vitest, Testing Library, axe, Playwright | Every pull request that touches `web/` |

### Merge gates

- Formatting and static analysis: ktlint, detekt, ESLint, Prettier.
- Compilation, unit, architecture, component and contract tests.
- Coverage from JaCoCo: at least 85% of lines in `domain` and `application` of each service, at least 90% in shared libraries; SonarQube Cloud requires at least 80% on new code.
- SonarQube Cloud quality gate: no new bugs, vulnerabilities or security hotspots left open; duplication on new code at most 3%.
- Supply chain: Trivy finds no fixable high or critical issue in dependencies, images or Terraform; Gitleaks finds no secret; every image has an SBOM and a Cosign signature.
- Deployment files: Helm lint and kubeconform pass; Kyverno policies pass in a dry run; `terraform fmt`, `validate` and tflint pass.
- Contract and documentation checks: OpenAPI lint, Conventional Commit format, and the required README, event catalog and runbook exist.

### Definition of done for a step

1. Acceptance criteria from the step brief are met and each has at least one test.
2. Tests were written before or together with the code, and the mutation score of new domain code is at least 70% in the nightly run.
3. Every gate above is green on the pull request.
4. Events, APIs and configuration changes are reflected in `contracts/` and the docs.
5. Dashboards, alerts and traces exist for any new endpoint or consumer.
6. The step runs in the local cluster and its smoke test passes.
7. An ADR exists for any decision that was not already recorded.

### Initial performance budgets

These are starting targets to calibrate on the local cluster: p95 under 200 ms for reads and under 400 ms for writes at the planned load, error rate under 0.5%, and no lost or duplicated event in resilience runs.

## CI/CD, GitOps and supply-chain security

GitHub Actions builds, tests and signs; Argo CD deploys whatever Git says. Nothing is pushed to a cluster by a pipeline.

### Local hooks (first gate)

- Managed with lefthook, installed by one Taskfile command.
- `pre-commit`: format, ktlint, detekt on changed files, Gitleaks on staged changes.
- `commit-msg`: Conventional Commit check.
- `pre-push`: unit and architecture tests for the affected modules, then the same Trivy and Terraform checks the pipeline runs.
- Claude Code hooks mirror these: after every file edit it formats; before it declares a step done it runs the full gate task.

### Pipelines

| Workflow | Trigger | What it does |
| --- | --- | --- |
| `pr-check` | Pull request | Detects changed paths, then runs lint, tests, contract checks, SonarQube Cloud scan, Trivy and Gitleaks only for the affected services and libraries |
| `pr-e2e` | Pull request labelled or touching gateway, contracts or `web/` | Creates a kind cluster, deploys the affected stack, runs the Playwright smoke test |
| `main-build` | Merge to `main` | Builds images with Jib, creates SBOMs, scans, signs with Cosign (keyless through GitHub OIDC), pushes to GitHub Container Registry, updates the image tag in the deployment manifests |
| `iac-check` | Changes under `infra/` | `terraform fmt`, `validate`, tflint, Trivy config scan, mock-provider tests, `terraform graph` published as an artifact; never `apply` |
| `nightly` | Schedule | Mutation tests, Schemathesis, full end-to-end, dependency and image rescans |
| `release` | Tag | Publishes shared libraries to GitHub Packages and generates the changelog from commits |

Path filters, Maven builds limited to the affected modules (-pl and -am) and caching (Maven repository, npm, Docker layers) keep minutes low, which keeps runs fast; standard runners are free on a public repository, while larger runners are always billed and are never used.

### GitOps with Argo CD

- App-of-apps layout: one root application creates a project per environment and one application per service.
- Environments are folders of Helm values and Kustomize overlays: `local` is real; `dev` and `prod` are modeled for Azure but never synced.
- Argo Rollouts performs canary releases using weighted routes on Envoy Gateway, with analysis steps that query Prometheus (error rate, latency) and abort automatically.
- Sync waves order infrastructure (CRDs, operators, databases, broker) before platform services and then product services.

### Supply-chain and runtime security

- **Build:** pinned base images, non-root containers, read-only filesystems, SBOM per image, vulnerability scan, signature.
- **Admission:** Kyverno blocks unsigned images, privileged pods, missing resource limits, `latest` tags and missing labels; it also enforces network policies and namespace quotas.
- **Network:** default-deny network policies; allow rules are part of each service’s chart.
- **Secrets:** never committed, because the repository is public: local secrets live in untracked files and CI secrets in GitHub Actions secrets, Kubernetes Secrets are generated from them by a Taskfile command, and a documented runbook covers rotation.
- **Dependencies:** Renovate opens grouped update pull requests; the same gates decide whether they merge.
- **Application security:** OWASP ZAP baseline scan against the local cluster in the nightly run, threat model per service in its architecture note, and a security review subagent on every pull request.
- **Deferred:** JFrog Artifactory and Xray (paid), a service mesh with mTLS, and image admission by attestation beyond signatures.

## Infrastructure as code and local runtime

Terraform describes the full Azure estate and is checked on every change, but no pipeline or hook can create anything in the cloud, so the cost stays at zero.

### Terraform for Azure, never applied

- **Modules:** network (virtual network, subnets, private DNS), AKS, container registry, PostgreSQL Flexible Server, Cosmos DB for MongoDB, Event Hubs, Key Vault, storage accounts, Log Analytics, managed identities, front door or application gateway, and Azure Policy assignments.
- **Environments:** `dev` and `prod` folders compose the modules with different sizes and settings.
- **What runs:** `fmt -check`, `init -backend=false`, `validate`, tflint with the Azure ruleset, Trivy configuration scan, `terraform graph` rendered to an image, and `terraform test` with `mock_provider` blocks that check module outputs and rules without credentials.
- **Real plan:** `terraform plan` needs an Azure login to read provider data and creates nothing; it stays optional and manual, and only if you decide to log in.
- **Safety rails:** CI holds no Azure credentials, Claude Code’s settings deny `terraform apply` and `terraform destroy`, and CODEOWNERS requires your review on `infra/`.

### Local Kubernetes runtime

- A k3d cluster inside WSL2 created by one Taskfile command; Envoy Gateway as the single entry point on `localhost` with local TLS from mkcert.
- Tilt rebuilds and live-updates the service you are editing; everything else comes from Argo CD, which tracks the repository.
- Operators install the stateful pieces: CloudNativePG, Strimzi, a MongoDB community operator, kube-prometheus-stack.
- One command resets the cluster and reseeds demo data, so any step can be verified from a clean state.

### Stack profiles and resource budget

The cluster has a small always-on core. Every other component is optional and can be switched on or off while the cluster keeps running; a profile is a named set of components. This is the main way the plan saves memory and cost. The figures are my estimates for planning; the skeleton phase measures the real numbers.

| Profile | Contents | Approximate RAM |
| --- | --- | --- |
| `min` | Cluster, PostgreSQL, Valkey, Envoy Gateway, Keycloak, Mailpit, the service being built and its direct dependencies (Kafka only when it publishes or consumes events) | 6 to 8 GB |
| `dev` | `min` plus Kafka, Debezium, schema registry, MongoDB, observability stack, Argo CD, Argo Rollouts, Kyverno, four to six services and the BFF | 12 to 16 GB (reached in pieces on a 10 GB limit) |
| `full` | `dev` plus every service, SeaweedFS, LiveKit and the full canary analysis | 28 to 32 GB (never run whole here) |

Your computer has 16 GB with about 10 GB free, so WSL2 is capped at 10 GB (memory=10GB and swap=4GB in .wslconfig). Everyday work runs `min`; the `full` profile is never run whole on this machine: one optional group at a time is added to min, and the remote Oracle server covers larger combinations.

### Switching components on and off

Each optional component is an Argo CD application with a small manifest that declares its layer, its dependencies and its memory request. One command starts a component together with what it needs, and another stops it and frees its memory. Stateful core pieces stay on; stateless services and tooling are the ones that get toggled.

| Component group | Layer | Approx RAM when on | Needs | Switch on when |
| --- | --- | --- | --- | --- |
| Cluster, Envoy Gateway, Keycloak, PostgreSQL, Valkey, Mailpit | Core, always on | 3.5 to 4.5 GB | None | Always |
| identity, tenant, audit | Core from phase 2 | 1 to 1.5 GB | Core | Any step that needs login or tenancy |
| Product services (for example food-catalog, nutrition, data-loader, bff-web, query-service) | Optional, per product | 0.3 to 0.5 GB each | Core, platform services, own stores | Working on that product |
| Kafka, Debezium and schema registry | Optional | 2.5 to 4 GB | PostgreSQL | Any step that publishes or consumes events |
| MongoDB | Optional | 0.5 to 1 GB | None | query-service read models, chat |
| Observability (Prometheus, Grafana, Tempo, Loki, Collector) | Optional | 2 to 3 GB | Core | Checking traces, dashboards and objectives |
| Argo CD, Argo Rollouts, Kyverno | Optional | 1 to 2 GB | Core | Canary, policy and GitOps checks |
| SeaweedFS and LiveKit | Optional | 0.5 to 1.5 GB | Core | Uploads and video sessions |
| SonarQube Cloud | Hosted, free for public repositories | 0 GB locally | GitHub Actions | Quality gate on every pull request |

- Commands in the Taskfile: `task stack:up <component>`, `task stack:down <component>`, `task stack:status` (what is on and the memory it uses) and `task stack:profile min|dev|full`.
- The Argo CD interface shows and controls the same applications, so no custom admin panel is built; Tilt and Headlamp are optional extras.
- While you develop, the service being built runs on your computer through Tilt and connects to the cluster, instead of running inside it.
- A service that is off must degrade cleanly: the gateway returns a clear error, the web app hides that feature, and tests cover the off state. Calls between services already use timeouts and circuit breakers.
- Memory is capped by design: the template sets requests and limits and a JVM heap of about 256 MB per service, and Kyverno rejects workloads without limits.
- A pipeline step renders the manifests of every profile without a cluster (helm template and kubeconform) and fails if a component is missing one of its declared dependencies.

### Feature flags (secondary layer)

Stack profiles are the main lever for cost. Feature flags are a smaller layer for application behavior and arrive after phase 2.

- Flags use the OpenFeature standard in platform-config, with a self-hosted flag service (Unleash, Flagsmith or flagd, chosen in an ADR) that runs only in profiles that need it. When no flag service is running, every flag takes its default from configuration, so nothing depends on it.
- Uses: hide an unfinished feature, roll out to some tenants or users, and kill switches for costly integrations such as photo analysis and AI assistance. Canary traffic stays with Envoy Gateway weights and Argo Rollouts.
- Not used for plans and limits (entitlements in the tenant service), for starting or stopping infrastructure (stack profiles) or for secrets.
- Every flag has an owner and an expiry date and is removed when its rollout ends.

### Hosting: local first, one free remote environment

The final solution is local and free, with one optional free remote environment. The facts below come from web search results in December 2026, not from opened pages, so recheck them in phase 0.

- **Local (primary).** Windows with WSL2 (Ubuntu). The repository, Docker Engine and the k3d cluster live inside WSL2, not on the Windows disk, for speed. WSL2 is capped at 10 GB. Everyday work runs the `min` profile plus one optional group at a time.
- **Remote (optional, free).** One Oracle Cloud Always Free Ampere A1 VM at the reduced allowance of 2 OCPUs and 12 GB ([InfoQ](https://infoq.com/news/2026/07/oracle-cloud-free-tier-limits/)), running k3s and Argo CD from the same manifests. You reach it by SSH tunnel and nothing is exposed publicly. It is created once by hand from a runbook, the account stays on the Always Free tier and is never upgraded to pay-as-you-go, and it serves integration checks and demos after phase 1. Oracle may reclaim idle instances (idle means 95th-percentile CPU under 20% over 7 days, per [Oracle’s documentation](https://docs.oracle.com/en-us/iaas/Content/FreeTier/resourceref.htm)) and capacity is sometimes unavailable, so it never gates a phase; if it disappears, the project continues locally.
- **Not used.** Vercel and similar hosts ([Vercel’s guidance](https://vercel.com/docs/frameworks/backend) says serverless functions have execution limits and should not subscribe to data events, so Kafka consumers, Keycloak and databases cannot run there), the PaaS free plans (Render, Railway, Fly.io: too small or time-limited), Hetzner and any other paid server, and the Azure free account ($200 of credit for 30 days, per [Azure](https://azure.microsoft.com/pricing/purchase-options/azure-account)).
- **Azure.** Terraform describes it and only validates it; nothing is applied.
- **Frontend.** The React app is served from the cluster behind Envoy Gateway, locally or on the Oracle server; there is no separate static host.

## Observability

Every request and every event carries one trace from the browser to the database and back, and each service gets logs, metrics, traces and a dashboard without extra work because the shared libraries and the service template wire them in.

### Trace propagation

1. The React app starts a trace with the OpenTelemetry web SDK and sends the W3C `traceparent` header, plus `baggage` with the tenant id.
2. Envoy Gateway forwards the headers and starts a span of its own through its OpenTelemetry tracing support.
3. The BFF and every service continue the trace through `platform-observability` and `platform-http-client`.
4. When a service writes an outbox row it stores the current `traceparent`; Debezium’s outbox router turns it into a Kafka header, so consumers continue the same trace or link to it.
5. Spans cover HTTP, database, Kafka produce and consume, and outbound calls to Stripe, the vision API and the LLM.

### Signals and conventions

- **Logs:** JSON on stdout with `trace_id`, `span_id`, `tenant_id`, pseudonymized `user_id`, service name and version; shipped to Loki by the OpenTelemetry Collector; personal data is redacted by the logging library.
- **Metrics:** RED (rate, errors, duration) per endpoint and consumer, JVM and connection-pool metrics, Kafka consumer lag, and business counters such as bookings confirmed or foods logged.
- **Outbox health:** age of the oldest unpublished outbox row and Debezium connector lag are first-class metrics, because they show whether any event is stuck.
- **Traces:** sampled at 100% locally, with tail sampling rules ready for a real environment; stored in Tempo.
- **Audit trail:** kept in its own store, separate from logs, and not subject to log retention.

### Dashboards, alerts and objectives

- A generated dashboard per service (traffic, errors, latency, JVM, database, consumers), and shared ones for the gateway, Kafka and Debezium, PostgreSQL, tenant usage, and each user journey.
- Alerts on SLO burn rate, outbox age, non-empty dead-letter topics, consumer lag, error spikes, failed Argo CD syncs and expiring certificates.
- Each critical journey (log a meal, book a class, pay, join a video session) has a written service-level objective, measured even locally; the canary analysis in Argo Rollouts reads the same metrics.

## Working method with Claude Code

Claude Code does not remember earlier sessions, so the repository is its memory: every rule, decision and next step is written down, and every session starts and ends by reading and updating those files.

### The operating system of the repository

| Piece | Purpose |
| --- | --- |
| `CLAUDE.md` (root and per folder) | Architecture rules, Kotlin conventions, commands to run, what never to do, how to write tests |
| `docs/plan/state.md` | Current phase, step in progress, decisions pending, known problems, next three steps |
| `.claude/settings.json` | Permissions: allow build and test commands; deny `terraform apply` and `destroy`, `kubectl` against any non-local context, force pushes, reading secret files |
| Hooks | After an edit: format. Before a command: block denied patterns. On stop: run the gate task and refuse to finish if it fails |
| Skills | Repeatable procedures: new service, new endpoint, new event, new migration, new saga, new dashboard, write an ADR, phase exit |
| Subagents | Independent reviewers with their own instructions: architecture, security, tests, infrastructure, documentation |
| Slash commands | `/plan-step`, `/implement-step`, `/gate`, `/adr`, `/phase-exit` |
| `docs/prompts/` | Versioned prompt templates reused by skills and subagents, including those used inside the product (food photo analysis, assistants) |

### The loop for every step

1. Read `CLAUDE.md` and `state.md`; take the next step from the phase checklist.
2. Write a step brief (template below) and, at the start of a phase, get your approval.
3. Contracts first: OpenAPI and event schemas, with generated code and contract tests.
4. Tests first: failing unit, architecture and component tests that express the acceptance criteria.
5. Implement the smallest change that passes, respecting the hexagonal layers.
6. Run `task gate` locally: it runs exactly the checks of the pull-request pipeline.
7. Commit with a Conventional Commit, push a branch, open a pull request from the template.
8. Wait for GitHub Actions; fix until green.
9. Run the reviewer subagents and address their findings.
10. Merge, update `state.md`, the changelog and any ADR, and write a short learning note for you.

### Step brief template

```markdown
# Step <phase>.<n>: <title>
Goal: one sentence.
In scope / out of scope:
Acceptance criteria: numbered, each testable.
Contracts touched: API paths, events, schemas.
Tests to write: unit, component, contract, e2e.
Operational: metrics, logs, dashboards, alerts, runbook.
Risks and ADRs needed:
Kotlin concepts introduced (for learning):
```

### Autonomy rules

- **Claude decides alone** inside a step: names, structure within the architecture rules, test design, refactoring.
- **Claude stops and asks** before: adding a technology not in the stack, reversing an ADR, anything that costs money (cloud, paid APIs, extra CI minutes), deleting or migrating existing data, relaxing a gate or a guardrail, and any security-sensitive design choice.
- **You approve** the step briefs at the start of each phase, ADRs, and the phase-exit review. Between those points the loop runs on its own.
- **Step size:** one pull request, roughly 400 changed lines excluding generated code, so reviews and failures stay small.
- **No placeholders:** a TODO must reference a tracked issue; stubs are not allowed on `main`.
- Usage limits: Claude Code on the Pro plan has a five-hour limit and a weekly limit shared with Claude chat ([Anthropic support](https://support.claude.com/en/articles/11145838-using-claude-code-with-your-pro-max-plan)). Steps stay small, state.md is updated after every step so work resumes cleanly, extra usage credits are declined, and the ANTHROPIC\_API\_KEY variable is never set, because it would bill API usage instead of using the subscription.

### Learning Kotlin along the way

The first service is built slowly and becomes the reference implementation that the generator copies. `CLAUDE.md` holds the Kotlin idioms to use (sealed interfaces, value classes, data classes, null safety, extension functions, careful use of coroutines) and each step ends with a short note explaining the new concepts it used.

## Phased roadmap

The work runs in ten phases; no phase starts until the previous exit gate is met and you have approved it. Phases 3, 4 and 8 can be reordered after phase 2 if your priorities change.

*Diagram: Platform first, then product lines in dependency order, then hardening (roadmap · 10 phases, dependencies between product phases)*

P0 Foundations · repo, rules, hooks\
P1 Platform skeleton · libraries, cluster, pipelines\
P2 Identity and tenancy · users, tenants, roles\
Product phases, order flexible after P2\
P3 Nutrition core · foods, diary, barcode\
P6 AI · photo and chat logging\
P4 Booking · schedules, rules, waitlist\
P5 Commerce · Stripe, credits, saga\
P7 Teleconsultation · video, notes, chat\
P8 Training · workouts, records, progress\
P9 Hardening and extras · load, resilience, GDPR export and erasure, accessibility, restore drill\
Every phase ends at its own exit gate; arrows mean needs.

AI logging needs the nutrition core, while commerce and video sessions need booking. Training depends only on phase 2.

| Phase | Delivers | Exit gate |
| --- | --- | --- |
| P0 Foundations | GitHub repository, branch protection, `CLAUDE.md`, ADR and step-brief templates, hooks, Taskfile, a `task doctor` check of local tools, pinned tool versions | `task doctor` passes and a first pull request merges through the pipeline |
| P1 Platform skeleton | Maven parent POM and BOM, shared libraries v0, service template and generator, local cluster with Envoy Gateway, Keycloak, PostgreSQL, Valkey, Kafka, Debezium, schema registry, observability, Argo CD, Argo Rollouts and Kyverno, stack profiles with a manifest per component and Taskfile commands to switch components on and off, pipelines and security gates, Terraform skeleton, React shell with login and tracing, a reference service | A reference entity travels from API through outbox and Kafka to a consumer and read model, visible as one trace in Grafana; a canary rollout runs with automatic analysis; the generator creates a new service that passes every gate with no manual edits |
| P2 Identity and tenancy | Identity (with consents), tenant (with entitlements) and audit services; invitations (emails go through a small mail port into Mailpit until the notification service replaces it in phase 4); roles and permissions; tenant switching in the web app; basic root console | End-to-end invitation journey; automated tests prove tenant isolation including row-level security; token claims verified at gateway and services |
| P3 Nutrition core | Food catalog, data loader (USDA, Open Food Facts, AESAN, BEDCA), diary, recipes, daily totals and targets, barcode lookup, query service for dashboards | Several hundred thousand foods loaded and searchable within the latency budget; daily totals match a reference calculation; search load test passes |
| P4 Booking and notifications | Resources, schedules, session types, booking rules, waitlist, check-in, iCal, staff roster, notification service with email and web push | No overbooking in a concurrency test on one slot; waitlist promotion works; reminders delivered with retries and dead-letter handling |
| P5 Commerce | Stripe in test mode: tenant plans, Connect, memberships, packs, credits ledger, invoices, webhooks; booking-and-payment saga | Webhook replays are harmless; the ledger reconciles with Stripe test data; saga compensation is tested for each failure point |
| P6 AI | Photo food logging with confirmation, feedback store, quotas and spend caps, conversational logging, prompt library | Evaluation set with a recorded accuracy report; cost per scan measured; all tests pass with mocked vendors |
| P7 Teleconsultation and chat | LiveKit rooms, appointment-to-room flow, session notes, forms, chat | Two browsers join a session in the local cluster; note permissions are tested; chat survives reconnects |
| P8 Training and progress | Exercise library, programs, workout logging, WOD and HYROX features, personal records, body metrics, health-data file import | Journeys pass end to end; leaderboards respect opt-in; imports are idempotent |
| P9 Hardening and extras | Load and resilience runs at a target volume sized to this hardware, security review, data export and erasure end to end, accessibility audit, backup and restore drill, public API and webhooks, offline diary | All budgets met; restore drill succeeds; export and erasure verified for every service holding personal data |

Phase 1 is split into four blocks, each with its own check: build and libraries, cluster and GitOps, pipelines and security, reference service and web shell. Every phase ends with a demo, green gates, updated ADRs and a learning note. The optional free remote environment on Oracle Cloud is set up after phase 1 and never blocks an exit gate.

## Risks and open decisions

The biggest risks are scope and local machine limits; both are handled by phases, exit gates and measured resource profiles.

### Risks

| Risk | Mitigation |
| --- | --- |
| Scope is several products at once | Phases with exit gates; a vertical slice per phase; products can be switched off per tenant |
| The full stack does not fit in local memory | Stack profiles that switch optional components on and off; measure real usage in phase 1; run the service being built on the host with Tilt; free Oracle Cloud server as a second environment |
| Microservice overhead slows delivery | Service generator, service budget, shared libraries, one reference service copied by all |
| AI-written code drifts in quality or style | Tests first, architecture tests, mutation testing, reviewer subagents, human review at phase exits |
| Context is lost between Claude Code sessions | `state.md`, step briefs, ADRs and `CLAUDE.md` are the memory; every session starts and ends with them |
| Data licences: Open Food Facts requires attribution and share-alike; supermarket scraping is legally uncertain | Provenance and licence stored per record; legal review before any commercial use; supermarket data kept out of the first release |
| Health data and GDPR | Consents, encryption, access logging, erasure and export tooling, no medical claims, human review of AI output; a data-protection impact assessment before real users |
| Free tiers and licences change (Kong, MinIO and Oracle already did) | Only open-source components behind standard APIs (Gateway API, S3, Kafka), so each can be swapped; the free-only audit is rechecked at the start of every phase |
| External API cost (Claude, vision, Stripe fees in live mode) | A free local vision model, the Claude adapter disabled until API credits exist, mocks in tests, quotas per plan; Stripe in test mode only |
| Slow or limited CI | Standard runners only (free and unlimited on public repositories), path filters, caching, nightly heavy jobs |
| Going live later needs a legal entity and payment verification | Out of scope now; the design keeps payments and tenancy compatible with it |

### Decisions closed, and what I still need

All decisions are closed. Nothing is left open except one input from you.

| Topic | Final decision |
| --- | --- |
| Hosting | Local first on Windows with WSL2 (10 GB cap, k3d); one optional free Oracle Cloud Always Free VM; Azure is validate-only |
| Computer | 16 GB RAM with about 10 GB for WSL2; `min` profile daily, one optional group at a time |
| Repository | Public repository github.com/adrianrevilla009/vivara with the MIT licence; the product is called Vivara and the root package is io.github.adrianrevilla009.vivara |
| Static analysis | SonarQube Cloud (free for public repositories) |
| Broker | Apache Kafka (KRaft, one broker) through Strimzi, an optional group |
| Identity and logs | Keycloak; Loki for logs |
| First product | Nutrition, after phase 2 |
| Frontend | shadcn/ui, Tailwind and the MIT shadcn-admin template; PWA, no React Native |
| Time zones and locale | UTC storage; tenant and location zones; token carries hints only |
| Languages | Spanish and English, Spain first |
| Build tool | Maven |
| Paid components | Audited and replaced; see the free-only audit |
| AI | Local vision model through Ollama; Claude API adapter built but disabled; Claude Pro covers Claude Code only |
| Everyday profile | `min` while developing, `dev` for integration checks |

Nothing blocks phase 0 any more. The repository exists at [github.com/adrianrevilla009/vivara](https://github.com/adrianrevilla009/vivara); its first step is to confirm it is public, add the MIT licence and check the name against domains and the EU trademark register.
