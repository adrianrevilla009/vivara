# Learning note: phase 1, block 3 (pipelines and security)

## Concepts

- **Keyless signing**: GitHub gives the job a short-lived identity token,
  Sigstore turns it into a certificate, and the signature lands in a public
  log. The cluster checks *which workflow on which branch* signed.
- **SBOM attestation**: the list of what is inside an image, signed and stored
  next to it.
- **Privilege separation in CI**: the job that runs third-party build plugins
  has a read-only token; the job that can sign runs no build.
- **Mutation testing**: PIT changes the bytecode and expects a test to fail.
  Coverage says a line ran; a killed mutant says a test would notice.
- **Terraform mocks**: `mock_provider` tests wiring and rules without a cloud
  account. It does not prove that Azure accepts the values.

## What went wrong, and the lessons

- Maven Central answers 429 to busy runner addresses. A cache without
  `restore-keys` is empty exactly when a POM changes.
- Maven's `-am -amd` leaves out the other dependencies of a dependant;
  `affected.sh` computes the dependants itself.
- A rejection test must check the *reason*: with a policy that fails closed,
  a missing image or a timeout also looks like a rejection.
- A plugin prefix such as `jib:` is resolved on the root project; use full
  coordinates when only `platform-parent` configures the plugin.

## Try it

`task scan`, `task mutation`, `task tools:install:iac && task iac:check`, and
`cosign verify` with the identity from `.github/workflows/main-build.yml` on
`ghcr.io/adrianrevilla009/vivara/image-probe:main`.
