# Phase 1 step briefs

## Step 1.1: Maven build, parent POM and BOM

Goal: one Maven reactor builds every Kotlin module with the same compiler
settings, quality plugins and pinned versions, and `task gate` runs it.

In scope: Maven Wrapper, root aggregator POM, `parent/platform-bom`,
`parent/platform-parent`, ktlint, detekt, JaCoCo coverage check, Maven
Enforcer, `task build` inside `task gate`, Maven cache in CI, ADR 0004.
Out of scope: PIT in CI (nightly pipeline, block 3), SonarQube Cloud
(block 3), Spring Boot starters (added with the first library that needs one).

Acceptance criteria:
1. `./mvnw verify` builds the reactor with JDK 21 and Maven from the wrapper.
2. Kotlin compiles with `jvmTarget` 21, strict JSR-305 and warnings as errors.
3. ktlint and detekt run in `verify` and fail the build on a violation.
4. JaCoCo fails `verify` below the module's line-coverage minimum
   (`coverage.line.minimum`, 0.90 for libraries).
5. Enforcer fails on a JDK or Maven older than the pins.
6. `task gate` runs the Maven build, so CI and the pre-push hook run it too.

Contracts touched: none.
Tests: the first library module (step 1.2) proves criteria 1 to 4 in CI; a
bats test checks that `task gate` includes the build.
Operational: none.
Risks and ADRs: ADR 0004 (build and code-quality tooling). detekt 1.x embeds
an older Kotlin compiler; if it rejects new syntax, the ADR records the
fallback.
Kotlin concepts: none yet (build only).

## Step 1.2: `platform-kernel` v0

Goal: the building blocks every service shares, with no framework.

Acceptance criteria:
1. `Result<E, A>`-style sealed outcome with `map`, `flatMap`, `fold`.
2. A clock abstraction (`java.time.Clock` based) and a fixed clock for tests.
3. UUIDv7 ids: time-ordered, version 7, variant bits correct, unique.
4. `Money` (amount and ISO 4217 currency, no floating point, no mixing of
   currencies) and `Quantity` with units.
5. Cursor pagination types (opaque cursor, page size limits).
6. `TenantId`, `ActorId` and an actor/tenant context value type.
7. Line coverage at least 90%.

Tests: unit tests per criterion. Kotlin concepts: value classes, sealed
interfaces, exhaustive `when`, `require`.

## Step 1.3: `platform-errors` v0

Goal: one error taxonomy and a framework-free `problem+json` model.

Acceptance criteria:
1. Error categories (validation, not found, conflict, forbidden,
   unauthenticated, rate limited, unavailable, internal) map to HTTP status.
2. Error codes are typed, namespaced and listed in a catalog; duplicates fail.
3. A `Problem` model follows RFC 9457 (type, title, status, detail, instance,
   extensions) and never exposes internal exception messages for internal
   errors.
4. Line coverage at least 90%.

## Step 1.4: `platform-testing` v0 with architecture rules

Goal: services get the hexagonal and shared-library rules as reusable tests.

Acceptance criteria:
1. Rules: `domain` depends on no other layer and no framework (Spring,
   Jakarta persistence, Jackson); `application` does not depend on adapters
   or bootstrap; adapters do not depend on each other's direction wrongly
   (`adapters-in` never on `adapters-out`); no package cycles.
2. Shared-library rule: `platform-*` code never depends on a service package.
3. Each rule passes on a well-formed fixture and fails on a broken fixture.
4. Test helpers: a frozen, steppable clock.
5. Line coverage at least 90%.

Risks and ADRs: ADR 0004 records ArchUnit instead of Konsist.

# Block 2: cluster and GitOps

Block check: every profile renders without a cluster and passes kubeconform
and the dependency check in `task gate`; in CI, `task stack:profile min`
brings the core up on a k3d cluster with every pod ready, and each optional
group (events, observability, gitops) switches on and off again on top of
`min`. Component memory is measured and recorded.

Design for the whole block: ADR 0005 (local stack and component manifests).

## Step 1.5: cluster tooling pins

Goal: CI and laptops install the cluster tools at pinned, checksum-verified
versions.

Acceptance criteria:
1. `tools/versions.env` pins kubeconform and yq next to k3d, kubectl and helm.
2. `install-tools.sh cluster` installs k3d, kubectl, helm, kubeconform and yq
   into the tools directory, verifying each published checksum.
3. `task doctor` checks kubeconform and yq in the `cluster` profile.

Tests: doctor bats tests for the new tools; the CI job of step 1.6 runs the
installer. Operational: none. Risks: none.

## Step 1.6: component manifests, profiles and the stack check

Goal: every component is described by a small manifest, profiles name sets of
components, and a check proves them consistent without a cluster.

Acceptance criteria:
1. `deploy/components/<name>/component.yaml` declares name, description,
   group, layer (`core` or `optional`), namespace, needs, memory (MiB), an
   optional Helm chart (pinned version) and an optional Kustomize directory,
   and readiness checks.
2. `deploy/profiles/{min,dev,full}.yaml` list components.
3. `stack.sh check` fails on: an unknown field value, a missing or unpinned
   chart version, a dependency that does not exist, a dependency cycle, a
   profile that names an unknown component, a profile that is not closed under
   `needs`, or a profile without every core component.
4. `stack.sh plan <component>` prints the install order (dependencies first).
5. `stack.sh render <profile>` renders every component (helm template,
   kustomize) and kubeconform validates the output; `task stack:check` runs
   both and is part of `task gate`.

Tests: bats tests on fixture components for each failure in criterion 3 and
for the install order. Risks: ADR 0005.

## Step 1.7: k3d cluster and stack commands

Goal: one command creates the cluster; components switch on and off while it
runs.

Acceptance criteria:
1. `deploy/local/k3d.yaml` defines cluster `vivara` (one server, no Traefik,
   ports 80 and 443 on the load balancer); `task cluster:up|down|reset`.
2. `task stack:up -- <c>` installs the component and its dependencies in
   order and waits for readiness; it records the component as on.
3. `task stack:down -- <c>` refuses while an on component needs it and
   refuses core components without `--force`; otherwise it uninstalls and
   deletes the namespace.
4. `task stack:status` lists components, on or off, declared and measured
   memory.
5. `task stack:profile -- <p>` switches on the profile's components and
   switches off optional components outside it.
6. Every command targets the `k3d-vivara` context only.

Tests: bats tests with fake `kubectl` and `helm` that record calls; a
`cluster-smoke` workflow creates k3d on the runner and runs the profile.

## Step 1.8: core components

Goal: the always-on core runs on k3d.

Acceptance criteria:
1. Envoy Gateway with a GatewayClass and the `vivara` Gateway on HTTP and
   HTTPS (`*.vivara.localhost`, mkcert certificate locally, self-signed in CI).
2. CloudNativePG operator and a single-instance PostgreSQL cluster.
3. Valkey (single instance, persistence on), Mailpit (UI routed through the
   gateway).
4. Keycloak in development mode with a `vivara` realm imported from Git,
   routed through the gateway.
5. Every workload sets requests and limits; `min` fits the plan's budget.
   Every component namespace denies ingress by default with NetworkPolicies
   that allow only the expected clients (the gateway, Vivara services).
6. The smoke test reaches Keycloak and Mailpit through the gateway.

## Step 1.9: events group

Goal: Kafka, Debezium and the schema registry switch on as one group.

Acceptance criteria:
1. Strimzi operator and a one-broker KRaft Kafka cluster (512 MB heap).
2. Debezium Kafka Connect (distributed mode, topics on Kafka), reachable for
   connector registration.
3. Apicurio Registry with KafkaSQL storage.
4. The smoke test switches the group on and off on top of `min`.

## Step 1.10: observability group

Goal: metrics, traces and logs switch on as one group.

Acceptance criteria:
1. Prometheus, Alertmanager and Grafana (slim kube-prometheus-stack).
2. Tempo and Loki in single-binary mode with local storage.
3. OpenTelemetry Collector receiving OTLP and exporting to Tempo, Loki and
   Prometheus; Grafana has the three data sources provisioned.
4. Grafana routed through the gateway; the smoke test switches the group on.

## Step 1.11: GitOps group

Goal: Argo CD shows and syncs the components; Argo Rollouts and Kyverno run.

Acceptance criteria:
1. Argo CD with an app-of-apps generated from the component manifests, so
   the components appear as Argo CD applications when the group is on.
2. Argo Rollouts with the Gateway API traffic-router plugin.
3. Kyverno with policies for resource limits, `latest` tags, privileged pods
   and required labels: enforced in Vivara namespaces, audit elsewhere.
4. A test proves Kyverno rejects a pod without limits in a Vivara namespace.
5. The smoke test switches the group on and off.

Delivery: two PRs. First Kyverno, the policies and Argo Rollouts; then Argo CD
with the generated applications. "Vivara namespace" for policy purposes means a
namespace labelled `vivara.io/policy=enforce`. The component namespaces of
third-party charts are not labelled, so they get warnings, not blocks.

# Block 3: pipelines and security

Rules for the block: every pipeline check has a local `task` command; no
pipeline holds cloud credentials; third-party actions are avoided when a
pinned, checksum-verified CLI does the job. Decisions: ADR 0006.

## Step 1.12: dependency scanning and updates

Goal: known vulnerable dependencies fail the gate, and updates arrive as
pull requests.

Acceptance criteria:
1. `task scan` runs Trivy on the repository's dependencies and fails on a
   fixable high or critical vulnerability; it is part of `task gate`.
2. Trivy is installed at its pin with a verified checksum by
   `install-tools.sh`.
3. `renovate.json` covers Maven, GitHub Actions, Helm charts in component
   manifests, container images and `tools/versions.env`; updates wait seven
   days after release, and are grouped.

Tests: bats: a POM with a known critical vulnerability fails the scan, a
clean one passes, and every pin in `versions.env` is known to Renovate or
listed as a manual one.

## Step 1.13: affected modules and SonarQube Cloud

Goal: a pull request builds only what it can affect, and new code passes the
SonarQube Cloud quality gate.

Acceptance criteria:
1. `tools/scripts/affected.sh <base>` prints the Maven modules a change
   touches, `all` when a shared input changes (root or parent POMs, wrapper,
   tool versions, workflows), or `none`.
2. `pr-check` builds the affected modules plus their dependants and
   dependencies; pushes to `main` always build everything.
3. A SonarQube Cloud job analyses with the JaCoCo reports and waits for the
   quality gate. Without `SONAR_TOKEN` it is skipped with a notice, so forks
   and an unconfigured project do not fail.

## Step 1.14: image pipeline

Goal: an image reaches GitHub Container Registry only when it is built with
Jib from a pinned base, scanned, listed in an SBOM and signed; Kyverno admits
only signed Vivara images.

Acceptance criteria:
1. `platform-parent` configures Jib: base image pinned by digest, non-root
   user, reproducible timestamps; a module opts in with one property.
2. `main-build` builds every opted-in module, scans the image with Trivy,
   creates an SBOM with Syft, pushes, signs by digest and attests the SBOM
   with Cosign (keyless, GitHub OIDC).
3. A Kyverno policy rejects unsigned `ghcr.io/adrianrevilla009/vivara/*`
   images in enforced namespaces.
4. Until the first service exists, a minimal probe image proves the pipeline,
   and the smoke test proves the policy with a signed and an unsigned image.

Out of scope: updating image tags in the deployment manifests, which needs
the first service's manifests (block 4).

## Step 1.15: Terraform skeleton and `iac-check`

Goal: the Azure estate has a tested Terraform skeleton that nothing can apply.

Acceptance criteria:
1. `infra/modules` holds the first modules (network, observability, registry,
   key vault, AKS); `infra/envs/dev` and `prod` compose them.
2. `task iac:check` runs `fmt -check`, `init -backend=false`, `validate`,
   tflint with the Azure ruleset, a Trivy configuration scan and
   `terraform test` with mock providers.
3. `iac-check` runs it on changes under `infra/`, publishes the graph as an
   artifact, holds no Azure credentials and never plans or applies.

Later phases add the remaining modules with the component that needs them.

## Step 1.16: nightly and release pipelines

Goal: slow checks run every night; a tag publishes the shared libraries.

Acceptance criteria:
1. `nightly` runs PIT mutation tests on every module with logic and fails
   under a 70% score, rescans dependencies and the published images.
2. `release` runs on a `v*` tag: full build, libraries to GitHub Packages, a
   GitHub release with notes from the merged commits. A pull request that
   touches it does a dry run that publishes nothing.

Out of scope until a service exists: Schemathesis, OWASP ZAP and full
end-to-end runs (block 4 and phase 2 add them to `nightly`).

# Block 4: reference service and web shell

Rules for the block: the reference service is the implementation the generator
copies, so every convention lives in it or in a shared library, never in a
document only. Its aggregate is a neutral `Item`; it holds no product concept.
Decisions: ADR 0007.

## Step 1.17: shared libraries for a service

Goal: what every service needs exists once, tested, before the first service.

Acceptance criteria:
1. `platform-errors` renders every failure of a Spring MVC service as
   `application/problem+json`, including framework, security and unexpected ones.
2. `platform-security` accepts only signed, unexpired tokens of the configured
   issuer and audience, and turns them into a `RequestContext`; a token without
   a tenant is refused.
3. `platform-persistence` runs work in a transaction bound to one tenant, and
   PostgreSQL row-level security hides every other tenant's rows.
4. `platform-idempotency` runs a command once per tenant and key, returns the
   first result on a retry and refuses the key for a different request.
5. `platform-outbox` writes an event in the caller's transaction with its
   `traceparent`; the inbox lets a consumer handle an event id once.
6. `platform-messaging` holds the event envelope, the Avro codec with schema
   revisions, and retry with a dead-letter topic.

Tests: PostgreSQL and Kafka through Testcontainers; no mocks of a database.

## Step 1.18: reference service

Goal: an `Item` travels from the API through the outbox and Kafka to a
consumer and a read model.

Acceptance criteria:
1. `POST /v1/items` needs a token and an `Idempotency-Key`, returns 201 with the
   id; a retry returns the same id; bad input is a 422 problem.
2. `GET /v1/items/{id}` reads the aggregate, `GET /v1/items` pages the read
   model with a cursor; another tenant sees neither.
3. Registering writes `ItemRegistered` in the same transaction.
4. The consumer updates the read model once per event id; a poison message goes
   to the dead-letter topic and does not block the partition.
5. The running API offers exactly the operations of its OpenAPI document.

Contracts: `contracts/openapi/reference/v1.yaml`,
`contracts/events/reference/item-registered/v1/`.

## Step 1.19: deployment, canary and image updates

Goal: the service runs in the cluster from Git and releases by canary.

Acceptance criteria:
1. A `reference` component (Rollout, routes, network policy, limits) switches on
   with its needs; its connector is registered; CDC has its own database role.
2. `main-build` writes the signed digest of each image to its deployment file.
3. An `e2e` workflow proves on k3d: the journey of step 1.18 through the
   gateway with a Keycloak token; one trace id holds the HTTP, database, Kafka
   consumer and read-model spans in Tempo, read through Grafana; a good canary
   is promoted by its analysis and a failing one is aborted.

## Step 1.20: service generator

Goal: `task service:new -- <name>` creates a service that passes every gate
with no manual edits.

Acceptance criteria:
1. It copies the reference service, its contracts and its component under the
   new name and registers modules and profiles; it refuses bad or used names.
2. CI generates a service and runs its build, tests and manifest checks.

## Step 1.21: web shell

Goal: a React shell with login, navigation and tracing.

Acceptance criteria:
1. Login with PKCE against Keycloak; the token stays in memory.
2. The item list and form use a client generated from the OpenAPI document.
3. A browser action and the service's spans share one trace.
4. English and Spanish; no axe violations; keyboard usable.
5. The owner approves screenshots of the layout before the merge.

## Step 1.22: nightly checks and exit gate

Goal: slow checks run every night on the running service.

Acceptance criteria:
1. `nightly` runs Schemathesis, an OWASP ZAP baseline and the end-to-end run.
2. Every exit criterion of phase 1 has a linked CI run.
