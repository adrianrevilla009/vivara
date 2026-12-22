# Phase 1: Platform skeleton

Exit gate: a reference entity travels from API through outbox and Kafka to a
consumer and read model, visible as one trace in Grafana; a canary rollout
runs with automatic analysis; the generator creates a new service that passes
every gate with no manual edits.

Phase 1 runs in four blocks, each with its own check. Briefs:
[`briefs/phase-1.md`](briefs/phase-1.md).

## Block 1: build and libraries (done)

Check: `./mvnw verify` runs inside `task gate` and in CI; the shared
libraries meet 90% line coverage; the architecture rules fail the build on a
layering violation (proved by tests on deliberately broken fixtures).

- [x] Step 1.1: Maven Wrapper, root build, `platform-parent` and
      `platform-bom`, ktlint, detekt and JaCoCo wired into the gate (ADR 0004) (#5)
- [x] Step 1.2: `platform-kernel` v0 (#6)
- [x] Step 1.3: `platform-errors` v0 (#7)
- [x] Step 1.4: `platform-testing` v0 with the hexagonal architecture rules (#8)
- [x] Block check met; learning note [`phase-1-block-1.md`](../learning/phase-1-block-1.md)

## Block 2: cluster and GitOps (done)

Check: every profile renders and validates without a cluster in `task gate`;
in CI the `min` profile comes up on k3d with every pod ready and each optional
group switches on and off on top of it; component memory is measured.

- [x] Step 1.5: cluster tooling pins (kubeconform, yq) and installer (#10)
- [x] Step 1.6: component manifests, profiles and the stack check (ADR 0005) (#11)
- [x] Step 1.7: k3d cluster and stack commands (#12)
- [x] Step 1.8: core components (Envoy Gateway, PostgreSQL, Valkey, Mailpit, Keycloak) (#13, #14, #15)
- [x] Step 1.9: events group (Strimzi Kafka, Debezium, Apicurio Registry) (#16)
- [x] Step 1.10: observability group (Prometheus, Grafana, Tempo, Loki, Collector) (#17)
- [x] Step 1.11: GitOps group (Argo CD, Argo Rollouts, Kyverno) (#18, #19)
- [x] Block check met; learning note

## Block 3: pipelines and security (done)

Check: every pipeline ran green on GitHub; an image built on `main` is scanned,
has an SBOM and a signature; the cluster admits it and rejects the same image
unsigned; nothing holds cloud credentials.

- [x] Step 1.12: dependency scanning in the gate, Renovate configuration (ADR 0006) (#21)
- [x] Step 1.13: affected-module builds and SonarQube Cloud (#22); the analysis
      starts once the owner adds `SONAR_TOKEN`
- [x] Step 1.14: signed image pipeline (#23) and signature policy (#27)
- [x] Step 1.15: Terraform skeleton and `iac-check` (#24, #25)
- [x] Step 1.16: nightly and release pipelines (#26)
- [x] Block check met; learning note [`phase-1-block-3.md`](../learning/phase-1-block-3.md)

## Block 4: reference service and web shell

Not started.
