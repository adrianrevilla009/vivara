# Changelog

All notable changes, newest first. Entries follow the merged pull requests;
from phase 1 the `release` workflow generates them from Conventional Commits.

## Unreleased

### Phase 1: Platform skeleton

- feat(deploy): only signed Vivara images in enforced namespaces (#27)
- feat(ci): nightly mutation tests and rescans, release pipeline (#26)
- feat(infra): registry, key vault and AKS modules (#25)
- feat(infra): Terraform skeleton with credential-free checks (#24)
- feat(ci): images built with Jib, scanned, described and signed on main (#23)
- feat(ci): affected-module builds and the SonarQube Cloud gate (#22)
- feat(ci): dependency scanning in the gate and Renovate configuration (#21)
- feat(deploy): Argo CD with one generated application per component (#19)
- feat(deploy): Kyverno policies and Argo Rollouts in the gitops group (#18)
- feat(deploy): observability group with Prometheus, Grafana, Tempo, Loki and a collector (#17)
- feat(deploy): events group with Kafka, Debezium Connect and Apicurio (#16)
- feat(deploy): Keycloak with a realm from Git and gateway routes (#15)
- feat(deploy): core components, Envoy Gateway, PostgreSQL, Valkey, Mailpit (#13, #14)
- feat(deploy): k3d cluster, stack commands and the cluster-smoke workflow (#12)
- feat(deploy): component manifests, profiles and the stack check (#11)
- build(tools): kubeconform and yq pins, cluster tool installer (#10)
- feat(platform-testing): hexagonal architecture rules and steppable clock (#8)
- feat(platform-errors): error taxonomy, code catalog and problem+json model (#7)
- feat(platform-kernel): time source, UUIDv7 ids, money, paging and request context (#6)
- build: Maven Wrapper, platform parent and BOM with quality gates (#5)

### Phase 0: Foundations

- feat(claude): Claude Code settings, guard hooks, slash commands and reviewer agents (#4)
- docs: operating manual, plan state, ADRs and step-brief template (#3)
- feat(tools): `task doctor` and lefthook git hooks (#2)
- ci: pull-request pipeline, pinned tool versions and commit format check (#1)
- chore: repository bootstrap with the MIT licence
