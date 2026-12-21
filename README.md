# Vivara

Multi-tenant wellness and fitness SaaS: nutrition, training, booking,
teleconsultation and commerce on one platform core.

Built in phases by Claude Code inside automatic quality gates. The full plan
lives in [`docs/plan/`](docs/plan/) and the current status in
[`docs/plan/state.md`](docs/plan/state.md).

## Quick start

Requirements and their pinned versions are listed in
[`tools/versions.env`](tools/versions.env).

```bash
task doctor   # check local tools against the pinned versions
task hooks    # install the git hooks (lefthook)
task gate     # run the same checks as the pull-request pipeline
```

## Licence

[MIT](LICENSE)
