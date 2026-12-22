# Architecture note: tenant

```mermaid
flowchart LR
  operator -->|/v1/root/tenants| operate[OperateTenants]
  admin[member] -->|/v1/members, /v1/invitations| manage[ManageMembers, ManageInvitations]
  invited[invited person] -->|/v1/invitations/accept| join[JoinTenant]
  operate & manage & join -->|one transaction| db[(tenant, member, invitation, outbox)]
  operate & manage --> mail[mail server]
  person[signed-in person] -->|/v1/me| active[ActiveTenant]
  active -->|tid, role, perms, tz, tenant_locale| keycloak[Keycloak]
  topics2[[the first two topics]] --> active
  db --> topics[[vivara.tenant.tenant.v1, vivara.tenant.membership.v1, vivara.audit.entry.v1]]
```

- **Rights are read from the tables** in the transaction that uses them. The
  token only says who is calling and which tenant they mean.
- **Changes to one tenant run one after another** (a lock on its row), so a
  plan's limit and the last admin hold under concurrent requests.
- **Creating a tenant** reserves its id under the `Idempotency-Key` first and
  creates it in a second transaction, so a retry finishes what a crash left.
- **Invitations**: the link holds a random secret, only its hash is stored. The
  mail is sent inside the transaction; without a mail server nothing changes.
- **The active tenant** is stored in Keycloak, which puts it in tokens. A switch
  writes it at once; changes made by others arrive through the service's own
  events. Work on one person's account happens one after another (a lock on the
  person), so a removal during a switch is never lost.
- **Row-level security** has a policy per reader: the tenant, the person (own
  memberships) and the operator (tenants, never people). See ADR 0010.

## Threats

| Threat | Answer |
| --- | --- |
| Reading or changing another tenant | Membership checked on every call; row-level security; foreign ids are a 404 |
| Giving oneself rights | Roles are changed, and staff is invited, only with `members:manage` |
| Stolen or guessed link | 256 random bits, seven days, one use, and the invited address must be verified |
| Link in logs | It travels after the `#` and in a request body, never in a URL the server sees |
| Stolen Keycloak client secret | It can edit every customer account; it lives only in the namespaces of the database, Keycloak and this service, and operators have another realm |
| Finding out who has an account | Refusals do not say whether an invitation is unknown, used or expired |
| A customer posing as operator | Operators have their own issuer, checked at the gateway and in the service |
