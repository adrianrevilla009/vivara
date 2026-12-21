# State

Updated: 2026-12-21

## Current phase

**Phase 1: Platform skeleton. Block 1 (build and libraries) is done; block 2
(cluster and GitOps) is next.** Checklist:
[`phase-1.md`](phase-1.md). Phase 0 is complete (owner exit review pending).

## Step in progress

Step 1.11: GitOps group, part 1 (Kyverno, policies, Argo Rollouts) in PR; Argo CD with generated apps follows. Block 2 briefs are in
[`briefs/phase-1.md`](briefs/phase-1.md) (steps 1.5 to 1.11).

## Done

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

None. ADRs 0001 to 0005 are accepted.

## Known problems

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

1. Block 2 (cluster and GitOps): write step briefs in `briefs/phase-1.md`
   for k3d, Envoy Gateway, the stack profiles and Argo CD.
2. Spring MVC adapter for `Problem` and Spring Boot starters, with the first
   service (block 4).
3. Wire `HexagonalArchitecture.check` into the service template (block 4).
