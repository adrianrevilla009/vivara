# ADR 0005: Local stack and component manifests

- Status: accepted
- Date: 2026-12-21
- Deciders: Claude Code (approval delegated by the owner)

## Context

The full stack needs about 28 to 32 GB and the laptop gives WSL2 10 GB, so the
plan asks for an always-on core and optional components that switch on and
off while the cluster runs, in named profiles, with one command each. Argo CD
is itself optional, so it cannot be the only way to install things. CI must
validate every profile without a cluster on free runners.

## Decision

- **One directory per component** in `deploy/components/<name>/` with a
  `component.yaml`: name, description, group, layer (`core` or `optional`),
  namespace, needs, `memoryMi` (approximate RAM when on), an optional Helm
  chart pinned to an exact version (OCI or a repository), an optional
  Kustomize directory applied after the chart, and readiness checks
  (`rollout: <kind>/<name>`, or `resource` plus `condition`).
- **Profiles** in `deploy/profiles/<name>.yaml` list components: `min`, `dev`
  and `full`. A profile must contain every core component and be closed under
  `needs`.
- **One namespace per component.** Switching a component off uninstalls it
  and deletes its namespace, which frees all of its memory; CRDs stay.
- **`tools/scripts/stack.sh`** (bash and yq) is the engine: `check`, `plan`
  and `render` need no cluster; later commands install with Helm and
  `kubectl apply -k` against the `k3d-vivara` context only. When the GitOps
  group is on, Argo CD applications are generated from the same manifests
  (step 1.11), so there is one source of truth.
- **`task stack:check`** runs `check` and renders every profile through
  `helm template` and `kubectl kustomize`, then kubeconform validates core
  kinds against upstream schemas and CRDs against the community CRD catalog.
  It is part of `task gate`.
- Plain manifests are preferred over charts for small components (Mailpit,
  Valkey, Keycloak in development mode); operators and charts are used where
  they carry real weight (CloudNativePG, Strimzi, Envoy Gateway, Argo CD,
  Kyverno, the observability stack). Bitnami charts and images are avoided
  because their free catalogue was reduced in 2025.

## Alternatives considered

- Argo CD as the only installer: it costs 0.5 to 1 GB and is not in `min`.
- Helmfile or Tilt profiles: another tool and DSL; Tilt stays for the inner
  loop of the service being built.
- A Kotlin or Python tool: more moving parts than a few hundred lines of bash
  tested with bats.

## Consequences

Adding a component is a directory plus a profile entry, and the gate proves
it consistent. kubeconform may lack schemas for a few CRDs; those are skipped
(reported in the summary) rather than failing, and the k3d smoke test covers
them on a real API server. Memory figures start as estimates and are replaced
by measured values from `stack status`.

## Addendum (block 2 delivery)

Components may declare an `after` script that runs once they are ready; Argo
CD uses it to create one manual-sync Application per component. Admission
policies are Kyverno `ValidatingPolicy` (CEL), enforced in namespaces labelled
`vivara.io/policy=enforce` and warning elsewhere, because Kyverno 1.20 no
longer accepts `ClusterPolicy`.
