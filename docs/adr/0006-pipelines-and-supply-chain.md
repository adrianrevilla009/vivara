# ADR 0006: Pipelines and supply-chain security

- Status: Accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

The plan asks for scanning, SBOMs, signatures and admission checks with free
tools on a public repository, with every check available locally.

## Decision

- **Pinned CLIs instead of third-party actions.** Only `actions/*` are used
  from the marketplace, pinned by commit. Trivy, Syft, Cosign, crane, Terraform and
  tflint are installed by `install-tools.sh` at the pins in
  `tools/versions.env`, with checksums verified. A compromised action tag
  therefore cannot reach the pipelines, and laptop and CI run the same tool.
- **Trivy** fails the gate on fixable high or critical vulnerabilities only.
  An unfixable finding is not something a pull request can act on; the
  nightly run rescans and picks it up when a fix appears.
- **Images** are built by Jib without a Docker daemon. The job that
  runs Maven has a read-only token; it scans a tarball and hands it to a second
  job that only pushes and signs, so a hostile build plugin cannot use the
  signing identity. Images are signed **by digest** with Cosign keyless signing: the
  identity is the `main-build` workflow on `main`, so there is no key to leak
  or rotate. Signatures are recorded in the public Rekor log, which is
  acceptable because the repository is public.
- **Kyverno** checks that exact identity, not just "some signature".
- **Renovate** proposes updates, waits seven days after a release (most
  malicious releases are found within days) and never merges by itself.
  Security updates skip the wait, and so do images and charts from
  registries that publish no release date.
- **SonarQube Cloud** is optional at run time: without its token the job is
  skipped with a notice.
- **Terraform** has no credentials anywhere; tests use mock providers.

## Alternatives considered

- Vendor actions (`trivy-action`, `cosign-installer`): convenient, but more
  third-party code with access to the job token.
- Cosign with a stored key: needs rotation and a secret.
- Dependabot: cannot update versions in `versions.env` or component manifests.

## Consequences

- Renovate and SonarQube Cloud need a one-time setup by the owner.
- Without network access to Trivy's database, `task gate` fails rather than
  passing without a scan.
- Signature checks need a reachable registry and Sigstore. The policy fails
  closed, so in enforced namespaces no pod starts while Kyverno cannot check.
- Known limits: checksums come from the same release as the archive, so they
  catch corruption and proxies, not a compromised release (the update wait
  covers that). The source scan reads compile and runtime dependencies from
  the POMs; test dependencies and Maven plugins are not scanned, and a version
  Trivy cannot resolve is not reported. The image scan reads the real jars, so
  it closes that gap for everything that is deployed.
