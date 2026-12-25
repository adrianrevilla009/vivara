# Vivara

Multi-tenant wellness and fitness SaaS: nutrition, training, booking,
teleconsultation and commerce on one platform core.

Built in phases by Claude Code inside automatic quality gates. The full plan
lives in [`docs/plan/`](docs/plan/) and the current status in
[`docs/plan/state.md`](docs/plan/state.md). A [security review](docs/security/README.md) says what is protected and how.

## Quick start

Requirements and their pinned versions are listed in
[`tools/versions.env`](tools/versions.env).

```bash
tools/scripts/install-tools.sh    # pinned repository tools, including task (no sudo)
export PATH="$HOME/.local/share/vivara-tools/bin:$PATH"
task tools:install:cluster        # k3d, kubectl, helm, kubeconform, yq, promtool
task doctor                       # check local tools against the pinned versions
task hooks                        # install the git hooks (lefthook)
(cd web && npm ci && npx playwright install chromium)   # browser of the web tests
task gate                         # run the same checks as the pull-request pipeline
```

To run it on a local cluster, follow
[Try it locally](docs/learning/phase-3.md#try-it-locally). Code:
[`services`](services) (`tenant`, `identity`, `audit`, `food-catalog`, `data-loader`,
`nutrition`, `query-service`, `booking`, `notification`, `billing`, `photo-analysis`, `video-sessions`, `chat`, `training`, `integration`, and `reference`, the one new services are copied from), [`web`](web/README.md),
[`contracts`](contracts/README.md), `libs/` and `deploy/`.

## Licence

[MIT](LICENSE)
