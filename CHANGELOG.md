# Changelog

All notable changes, newest first. Entries follow the merged pull requests and
are written by hand; the `release` workflow generates the notes of each GitHub
release separately.

## Unreleased

### After the plan

- feat(preview): try the app in a free codespace, also from a phone

### Phase 9: Hardening

- docs(plan): the exit gate of phase 9 and its evidence
- fix(gateway): requests that are too long get a problem, not a page of the server
- fix(web): the chat stops waiting when its page is gone
- fix(security): fixed addresses for Keycloak, and limits for people, JSON, files, photos, mails and reports
- test(web): every page with the keyboard alone and at 400% zoom
- test(load): bookings and diaries under load, and crashes that lose nothing
- test(e2e): all databases are lost and come back as of a moment in time
- feat(backup): copies of PostgreSQL and MongoDB, and a restore that forgets erased people again
- feat(web): the diary works without a connection
- test(e2e): a program of a centre plans, hears what happens and has its limits
- feat(web): keys, webhooks and a description of the public API
- feat(integration): keys for programs and signed webhooks
- feat(privacy): people take their data along and delete their account, in every service

### Phase 8: Training and progress

- test(e2e): people train, compare themselves and take in files twice
- feat(web): training, timer, body figures and a calendar of everything
- feat(training): workouts, records, programs, workouts of the day, leaderboards and files of health data

### Phase 7: Teleconsultation and chat

- test(e2e): the chat goes on after lost connections and pods
- feat(web): conversations, groups and reported messages
- feat(notification): messages about unread messages
- feat(chat): conversations, read marks, a stream of news and moderation, with MongoDB
- test(e2e): two people meet on video, and notes keep their readers
- feat(web): appointments, video and notes
- feat(notification): messages about appointments
- feat(video-sessions): offers, appointments, rooms, answers and notes, with LiveKit

### Phase 6: AI

- test(e2e): a photo becomes a meal, a sentence corrects it
- test(photo-analysis): accuracy report with 40 real dishes and 20 sentences
- feat(web): log food with a photo or in words
- feat(photo-analysis): foods from photos and sentences, confirmed by the person

### Phase 5: Commerce

- test(e2e): a centre is paid, and credits pay for a class
- feat(web): shop, credits at the desk, sales and plan
- feat(booking): seats first, then credits, each undone when the other fails
- feat(tenant): a tenant's plan follows its subscription
- feat(billing): products, credits ledger, memberships and tenant plans

### Phase 4: Booking and notifications

- build(tools): pin promtool for the tests of the alert rules
- test(e2e): one seat, two people, a broken mail server
- feat(web): timetable, bookings, class lists, planning and notifications
- feat(observability): alerts for dead letters, unread events and failed messages
- feat(notification): email and web push with reminders and retries
- feat(booking): classes, bookings, waitlist and check-in

### Phase 3: Nutrition core

- test(load): the food load shows what else keeps the machine busy (#54)
- test(e2e): nutrition journey, real foods and search under load; faster search for common
  words, faster sending of a new source (#53)
- build(tools): pin k6 for the search load test (#51)
- feat(web): diary, food search, recipes, targets and trends (#52)
- feat(query-service): days of a period with goals and averages (#52)
- feat(nutrition): daily targets and recipes (#50)
- feat(nutrition): food diary with daily totals (#50)
- feat(data-loader): load foods from USDA and Open Food Facts (#49)
- feat(food-catalog): import foods from the data loader's events (#48)
- feat(food-catalog): find foods by name and barcode, add own foods (#47)

### Phase 2: Identity and tenancy

- docs(plan): close phase 2 with its exit evidence (#46)
- feat(web): tenants, invitations, consents and the operator console (#45)
- feat(identity): register people and keep their consents (#44)
- feat(tenant): switch tenants and put the active one in tokens (#43)
- feat(tenant): add the tenant service (#42)
- feat(audit): add the audit service (#41)
- feat(platform-audit): add permissions, operator access and the audit trail (#40)

### Phase 1: Platform skeleton

- feat(web): the "Soft Horizon" theme (#39)
- docs(plan): close phase 1 with its exit evidence (#38)
- feat(web): web app shell with login, tracing and nightly checks (#37)
- feat(tools): create a service from the reference service (#36)
- fix(platform-errors): answer malformed input with a client error (#35)
- feat(reference): release by canary and prove the journey end to end (#34)
- feat(platform): give services a database, change stream and login claims (#33)
- feat(reference): the reference service from API to read model (#32)
- feat(platform-outbox): transactional outbox, inbox and messaging (#31)
- feat(platform-security): tokens, tenant isolation and idempotency (#30)
- feat(platform-errors): problem+json for Spring MVC, test containers (#29)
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
