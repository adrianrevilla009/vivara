# State

Updated: 2026-12-22

## Current phase

**Phase 1: Platform skeleton. Blocks 1 (build and libraries), 2 (cluster and
GitOps) and 3 (pipelines and security) are done; block 4 (reference service
and web shell) is next.** Checklist:
[`phase-1.md`](phase-1.md). Phase 0 is complete (owner exit review pending).

## Step in progress

None. Block 4 starts with its step briefs in
[`briefs/phase-1.md`](briefs/phase-1.md).

## Done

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

None. ADRs 0001 to 0006 are accepted.

## Waiting for the owner (nothing blocks on it)

- SonarQube Cloud: import the project and add `SONAR_TOKEN`
  ([runbook](../runbooks/sonarqube-cloud.md)). Until then the step is skipped.
- Renovate: install the GitHub app on the repository (<https://github.com/apps/renovate>).
  Until then no update pull requests are opened.
- Branch protection on `main` (see below).

## Known problems

- `main-build` does not update image tags in deployment manifests yet: there
  is no Vivara workload to deploy. Block 4 adds it with the first service.
- `nightly` has no Schemathesis, ZAP or end-to-end jobs until a service exists.
- `release` was proven with a dry run only; no version is tagged yet.
- Maven Central rate limits GitHub runners (HTTP 429). Keep the Maven cache
  steps with `restore-keys`, and scan after the build.
- Terraform cannot download providers inside Claude's cloud sandbox (the
  registry is blocked): use a filesystem mirror filled from
  releases.hashicorp.com, or rely on the `iac-check` workflow.
- Kyverno 1.20 removed the legacy `ClusterPolicy`; policies are
  `ValidatingPolicy` (CEL). Pod logs are not collected yet (first service);
  Keycloak has no persistence until phase 2.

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

## Next three steps

1. Block 4: write its step briefs in `briefs/phase-1.md` (service template and
   generator, reference service, web shell).
2. Spring MVC adapter for `Problem` and Spring Boot starters, with the first
   service; set `<image.name>` on its bootstrap module and let `main-build`
   update its image digest in Git.
3. Wire `HexagonalArchitecture.check` into the service template.
