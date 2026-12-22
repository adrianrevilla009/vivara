# Learning note: Phase 1, block 2, cluster and GitOps

## What was built

- A k3d cluster config and `task cluster:*` commands, plus a stack engine
  (`tools/scripts/stack.sh`) that switches components on and off from
  manifests in `deploy/components/`, with profiles `min`, `dev`, `full`.
- Core: Envoy Gateway, CloudNativePG, Valkey, Mailpit, Keycloak. Groups:
  events (Strimzi Kafka, Debezium, Apicurio), observability (Prometheus,
  Grafana, Tempo, Loki, OpenTelemetry Collector), gitops (Kyverno, policies,
  Argo Rollouts, Argo CD).
- A `cluster-smoke` workflow that brings `min` up on a free runner and
  switches each group on and off.

## Concepts introduced

- **Gateway API**: routes attach to a shared Gateway; namespaces opt in by
  label.
- **Kafka KRaft and Strimzi**: no ZooKeeper; operators own the Kafka CRs.
- **Admission policy as code**: Kyverno `ValidatingPolicy` with CEL
  expressions. Kyverno 1.20 removed `ClusterPolicy`, so older tutorials fail.
- **Argo CD app-of-apps, manual sync**: one Application per component shows
  Git against the cluster without taking over installs.

## What went wrong, and the lessons

- Charts and operators fail in ways a render cannot show (probes, CRD
  ordering, finalizers, OOM-killed sidecars). Reproduce the config error
  locally (render, or run the image's `validate`) before spending a 15 minute
  CI cycle.
- Operator-owned objects (Prometheus, Alertmanager) need a `cleanup` hook
  before uninstall, or the namespace sticks in Terminating.
- k3s bundles Gateway API CRDs that clash with Envoy Gateway's; disable them
  in the k3d config.
- Read CI logs per job id for the current head SHA; old wakes refer to old
  commits.
- Do not use `grep -q` under `pipefail` in workflow scripts.

## Try it

`task tools:install:cluster && task cluster:up && task stack:profile -- dev`,
then open `argocd.vivara.localhost`, `grafana.vivara.localhost` and
`auth.vivara.localhost`.
