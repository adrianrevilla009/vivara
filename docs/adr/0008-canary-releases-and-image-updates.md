# ADR 0008: Canary releases and image updates

- Status: accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

The plan asks that `main-build` updates the image in the deployment manifests
and that Argo Rollouts releases by canary on Envoy Gateway, and leaves the
traffic-router plugin to be verified.

## Decision

- **Every service is a `Rollout`** with a stable and a canary Service behind one
  `HTTPRoute`; the Gateway API plugin edits the weights. The controller needs
  about 32 MiB, so services depend on it in every profile.
- **The analysis judges the canary's own requests** (error rate under 1%, p95
  under 400 ms), told apart by the pod template hash, which each pod sends as
  the resource attribute `vivara.revision`. Health probes do not count. Without
  traffic or Prometheus the result is inconclusive and the release waits for a
  person: `kubectl argo rollouts promote`.
- **`main-build` commits the signed digest to `main`** in a separate job, the
  only one with `contents: write`. It runs no build code. The commit touches
  `deploy/` only, and only the run of the newest relevant commit writes it.
- **What the canary does not limit**: it migrates the database at start and joins
  the consumer group at once, whatever its share of requests. Migrations must
  therefore work with the previous version (expand, release, contract later), and
  event handling is proven by tests, the inbox and the dead-letter topic. A
  dead-letter metric joins the analysis with the first business consumer.

## Alternatives considered

- Argo CD Image Updater: one more controller, and it needs the group running.
- A pull request per digest: pull requests opened with the job token start no
  checks, and the image was already tested before the merge.
- Comparing canary and stable: more robust with much traffic; with little local
  traffic fixed limits are easier to read.

## Consequences

When branch protection is switched on, `main-build` needs a bypass for the
`github-actions` app, or this job fails (the images are still published).
