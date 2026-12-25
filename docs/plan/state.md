# State

Updated: 2026-12-25

## Current phase

**All phases of the plan (0 to 9) are complete.** The last one was phase 9: Hardening and extras ([plan and evidence](phase-9.md#exit-gate),
ADRs [0017](../adr/0017-export-and-erasure.md), [0018](../adr/0018-public-api-and-webhooks.md), [0019](../adr/0019-offline-diary.md) and
[0020](../adr/0020-backups-and-restore.md)).

## Step in progress

Preview in a free GitHub Codespace ([brief](briefs/preview.md), [ADR 0021](../adr/0021-preview-in-a-codespace.md),
[runbook](../runbooks/preview.md)). The owner has no computer at hand and wants no host that asks for a credit card. Next: the owner opens
one on the phone; what a real codespace does differently from the `preview` workflow is not known yet.

## Done

- Step 9.7: exit gate ([evidence](phase-9.md#exit-gate)), [security review](../security/README.md) with nine findings fixed, and an accessibility audit of every page with
  axe, the keyboard alone and 400% zoom.
- Step 9.6: `load` (weekly, or by hand) runs food search, a day of bookings and diaries, and crashes under load.
- Step 9.5: `backup` copies PostgreSQL and MongoDB; the `recovery` suite deletes everything and gets it back.
- Step 9.4: the diary keeps days, foods and recipes on the device and sends entries once when the connection is back.
- Steps 9.2 and 9.3: `integration` with keys for programs, limits at the gateway, signed webhooks and a page that documents
  the open operations.
- Step 9.1: every service exports and erases what it has about a person; `identity` asks them until all have answered.
- Step 8.6: exit gate: the `training` job of `e2e` ([evidence](phase-8.md#exit-gate)).
- Steps 8.1 to 8.5: `training` with workouts, records, programs, workouts of the day, benchmarks, leaderboards for those who
  want to be seen, body figures and files of health data, and the screens with a timer and a calendar of everything.
- Step 7.7: exit gate: the `video` and `chat` jobs of `e2e` ([evidence](phase-7.md#exit-gate)).
- Steps 7.5 and 7.6: `chat` with MongoDB, a stream that says where something changed, moderation, mails
  about unread messages, and the screens.
- Steps 7.1 to 7.4: `video-sessions` with LiveKit, messages about appointments, and the screens.
  An existing cluster needs `task cluster:reset` for the video port.
- Step 6.5: exit gate: the `nutrition` job of `e2e` ([evidence](phase-6.md#exit-gate)).
- Step 6.4: accuracy report ([numbers](../evaluation/README.md)).
- Step 6.3: "Photo or words" in the diary: guesses are checked, corrected and logged.
- Step 6.2: `photo-analysis` with a queue, quotas, a spending limit and feedback; Ollama, Claude (off)
  and a stand-in as models.
- Step 6.1: phase plan, ADR 0014 and prompt library.
- Step 5.6: exit gate: the `commerce` job of `e2e` ([evidence](phase-5.md#exit-gate)).
- Step 5.5: shop, credits at the desk, sales, plan and comparison of the books in the web app.
- Step 5.4: classes that cost credits: `booking` takes the seat, then `billing` the credits, and each
  is undone when the other fails.
- Step 5.3: the plan of a tenant follows its subscription.
- Step 5.2: `billing` with products, credits ledger, memberships, invoices, webhooks and refunds, and a stand-in
  for Stripe.
- Step 5.1: phase plan and ADR 0013.
- Step 4.6: exit gate: the `booking` job of `e2e` ([evidence](phase-4.md#exit-gate)).
- Step 4.5: timetable, bookings, class lists, planning and notifications in the web app, also as an
  app on the Home Screen.
- Step 4.4: alerts for dead letters, unread or growing replication slots, consumers that fall
  behind and failed messages, tested with `promtool`.
- Step 4.3: `notification` with email, web push, reminders, preferences, quiet hours, five attempts
  and a list of failed messages for operators.
- Step 4.2: `booking` with places, weekly and single classes, bookings, waitlist, strikes,
  check-in and calendar file. Two hundred requests at once for one class fill exactly its seats.
- Step 4.1: phase plan and ADR 0012.
- Step 3.9: exit gate: the `nutrition` job of `e2e` and the weekly `load` workflow
  with 690,612 real foods; search p95 110 ms at 40 requests per second.
- Step 3.8: diary, food search, recipes, targets and trends in the web app.
- Step 3.7: `query-service` with the days of a period, goals and averages.
- Step 3.6: targets (by hand or proposed) and recipes in `nutrition`.
- Step 3.5: `nutrition` with the diary, daily totals (checked against an independent
  calculation) and the consent for health data.
- Step 3.4: `data-loader` for USDA and Open Food Facts. BEDCA and AESAN wait until
  their reuse is settled (see the brief).
- Step 3.3: `food-catalog` takes foods for everybody from `vivara.data-loader.foods.v1`.
- Steps 3.1 and 3.2: phase plan, ADR 0011, `food-catalog` with search, barcodes
  and own foods. Measured with 500,000 synthetic foods on 4 cores: search p95
  74 ms at 40 requests per second.
- Steps 2.1 to 2.10 (phase 2): audit trail libraries (#40, ADR 0010), audit
  service (#41), tenant service (#42), active tenant, token claims and Keycloak
  on PostgreSQL (#43), identity service (#44), web app and the end-to-end
  invitation journey (#45).
- Steps 1.17 to 1.22 (block 4): shared libraries (#29 to #31, ADR 0007),
  reference service (#32), deployment, canary and image updates (#33, #34, ADR
  0008), API input fixes (#35), service generator (#36), web app and nightly
  checks (#37, ADR 0009), the "Soft Horizon" theme the owner chose (#39).
- Steps 1.12 to 1.16 (block 3): Trivy in the gate, Renovate config, affected
  builds, SonarQube Cloud step, signed images with SBOM, Kyverno signature
  policy, Terraform skeleton, nightly and release workflows (#21 to #27, ADR
  0006). Mutation scores: kernel 77%, errors 85%, testing 80%.
- Step 1.10 and 1.11: observability group (#17) and GitOps group (#18, #19).
  Block 2 check met: every profile renders and validates in `task gate`; in
  CI `min` comes up with every pod ready and the events, observability and
  gitops groups each switch on and off. Measured on k3d: core about 700 MiB,
  events about 680, observability about 1409, gitops about 242 (Argo CD 131,
  Kyverno 79, Rollouts 32).
- Step 0.0: repository bootstrapped (MIT licence, README, editor settings).
- Step 0.1: pull-request pipeline, pinned tool versions, commit format check (#1).
- Step 0.2: `task doctor` with profiles and lefthook git hooks (#2).
- Step 0.3: `CLAUDE.md`, plan state, ADRs 0001 to 0003, templates (#3).
- Step 0.4: Claude Code settings, hooks, slash commands, reviewer agents (#4).
- Step 1.1: Maven Wrapper, parent POM and BOM, ktlint, detekt, JaCoCo and
  enforcer in `task gate` (#5, ADR 0004).
- Step 1.2: `platform-kernel` v0 (#6).
- Step 1.3: `platform-errors` v0 (#7).
- Step 1.4: `platform-testing` v0 with ArchUnit hexagonal and shared-library
  rules, steppable clock (#8). Block 1 check met (coverage: kernel 94%, errors
  94%, testing 98%).
- Step 1.5: kubeconform and yq pinned; `install-tools.sh cluster` (#10).
- Step 1.9: events group: Strimzi Kafka (KRaft), Debezium Connect, Apicurio
  Registry (#16). Declared 1728 MiB for the group; measured about 680 MiB idle.
- Step 1.8: core components: Mailpit, Envoy Gateway with local TLS,
  PostgreSQL, Valkey, Keycloak (#13, #14, #15). Measured on k3d: whole core
  about 700 MB.
- Step 1.7: k3d cluster, `stack up|down|status|profile`, `cluster-smoke`
  workflow (#12).
- Step 1.6: component manifests, profiles, `stack.sh check|plan|render`,
  `task stack:check` in the gate, Mailpit component (#11, ADR 0005).

## Decisions pending

None. ADRs 0001 to 0021 are accepted.

## Waiting for the owner (nothing blocks on it)

- SonarQube Cloud: import the project and add `SONAR_TOKEN`
  ([runbook](../runbooks/sonarqube-cloud.md)). Until then the step is skipped.
- Renovate: install the GitHub app on the repository (<https://github.com/apps/renovate>).
  Until then no update pull requests are opened.
- Stripe: a free account and its **test** keys ([runbook](../runbooks/stripe.md)). Until then payments were proven
  only against our stand-in and Stripe's own `stripe-mock`.
- Claude for photos: only if the owner wants to pay for it. It needs a key, a monthly limit and a consent text that
  names Anthropic ([runbook](../runbooks/food-model.md)).
- Branch protection on `main` (see below).

## Known problems

- What the security review left open, and what of it the owner decides: [list](../security/README.md#known-and-open).
- The open model for photos guesses weights worse than a constant would
  ([report](../evaluation/README.md)). Before real users: a larger model on a graphics card, Claude, or no guess of the weight.
- While a release of `booking` is a canary, the old version does not know that a class can cost
  credits and books it for free. Before real users: release first a version that knows prices, then set them.
- New permissions of a role (phase 4: `classes:manage`, `bookings:manage`; phase 7: `appointments:manage`, `chat:moderate`; phase 8: `training:manage`; phase 9: `integrations:manage`) reach people who are
  members already when they next choose their tenant. Before real users: write them to
  Keycloak for everybody when a release changes a role.
- `load` depends on the machine CI gives it: p95 between 61 and 377 ms for the same
  code. When it fails, read the lines that begin with `machine:` and `database:` in its
  log before changing the search. Keep the budget at 200 ms.
- `query-service` cannot rebuild days older than seven days from the topics, which do
  not keep health data for ever. Before real users: a way to publish them again from
  `nutrition`.
- When branch protection is on, `main-build` needs a bypass for the
  `github-actions` app to commit image digests (ADR 0008).
- Not built yet, by design: a dashboard per service, a span of the gateway
  itself, registration of event schemas in Apicurio, log redaction.
- Alerts reach Alertmanager only; nobody is written to yet. That needs an address from the owner.
- The `reference` topic list includes `reference.message`, which only holds
  Debezium heartbeats.
- With no pod ready, the gateway's 503 has no body (see the service's runbook).
- The texts of the consents are short stand-ins without legal review. Terms and
  a privacy policy are needed before real users. When a text changes, raise its
  version in the identity service and in `web/src/api/identity.ts` together.
- A cluster created before phase 2 needs `task cluster:reset`: Keycloak moved to
  PostgreSQL, and its realm files are imported only once. One from before phase 9 needs it too: the client of `integration` came then.
- A role change reaches a token at most five minutes after Keycloak was updated,
  and that update waits while Kafka or Keycloak is down (ADR 0010).
- Before real users: reconcile Keycloak accounts with memberships, and narrow
  what the tenant service's Keycloak client may do (ADR 0010).
- `release` was proven with a dry run only; no version is tagged yet.
- `IntegrationServiceTest` hung once in CI, before its first event, and passed more than fifty repeats. Since then a test ends after
  five minutes and prints its threads: read that dump if it happens again.
- GitHub limits how often runners fetch the schemas of manifests. The gate keeps them between runs; a first run without
  that cache may need a second try.
- Maven Central rate limits GitHub runners (HTTP 429). Keep the Maven cache
  steps with `restore-keys`, and scan after the build.
- Terraform cannot download providers inside Claude's cloud sandbox (the
  registry is blocked): use a filesystem mirror filled from
  releases.hashicorp.com, or rely on the `iac-check` workflow.
- Kyverno 1.20 removed the legacy `ClusterPolicy`; policies are
  `ValidatingPolicy` (CEL). Service logs leave through the OpenTelemetry agent
  to Loki, which no test covers yet.
- k3d cannot run inside Claude's cloud sandbox (its helper images come from
  a blocked host), so cluster behaviour is verified only by the
  `cluster-smoke` workflow and later by the owner locally.

- Branch protection on `main` must be enabled by the owner in the GitHub UI:
  this session's GitHub access cannot change repository settings. The same
  access cannot delete remote branches, so merged branches stay until the
  owner enables "Automatically delete head branches".
- The name "Vivara" is already a registered trademark (a jewellery brand,
  including international registrations). Fine for a learning project; needs
  a legal check before any commercial use.

- Before real users: the consent for health data (version 1) says that the
  centre may use the data, while the diary promises that staff cannot see it.
  The owner decides on a text that names the diary, the targets, and the answers and
  notes of appointments, which a professional reads or writes; it needs version 2
  in identity, nutrition, photo-analysis, video-sessions and the web app.
- A service hears of people from the topic of memberships, which keeps seven days. So `booking`, `video-sessions` and `chat`
  refuse who left, but take an unknown person id that staff send for somebody of the tenant. Before real users: ask
  the tenant service, or keep that topic for ever.
- The barcode camera needs a browser with `BarcodeDetector` (Chrome on
  Android and macOS); elsewhere the button is absent and the digits are typed.

## Next steps

Everything the plan asks for is built. What real users need first is under "Known problems" and in the
[security review](../security/README.md). A new phase begins with the owner's choice.

Beside that the owner decides on the text of the consent for health data (see Known problems), and looks at the
new screens on a local cluster ([Try it locally](../learning/phase-3.md#try-it-locally)).
