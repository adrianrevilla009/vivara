# ADR 0010: Identity and tenancy

- Status: accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

One login can belong to several tenants with a different role in each. Tokens
must name the active tenant, services must not call each other on every
request, and platform operators need access across tenants without being
members. The plan asks to decide whether Keycloak Organizations replaces our
own memberships.

## Decision

- **The tenant service owns memberships**, not Keycloak Organizations. Roles,
  limits and events per membership are our domain; Organizations has no role
  per membership and would be a second source of truth.
- **The tenant service writes the active tenant to Keycloak** as user
  attributes (`tid`, `role`, `perms`, `tz`, `tenant_locale`), and plain attribute
  mappers put them in the token. People cannot edit these attributes. Switching
  writes them at once and the web app renews its token; changes made by others
  follow through events, so an outage of Keycloak delays them and loses none.
- **Tokens live five minutes**, so a removed member loses access elsewhere five
  minutes after Keycloak has been updated, which normally takes a second and
  waits while Keycloak or Kafka is down. The tenant service itself checks its own tables on every
  call, not the token.
- **Permissions travel in the token** (`members:invite`), so a service checks a
  permission and never needs to know the roles.
- **Operators live in a separate realm** (`vivara-root`). Operator endpoints sit
  under `/v1/root/` and accept only that issuer, at the gateway and in the
  service; everything else accepts only the other one.
- **Row-level security has three bindings**: a tenant, a person (own memberships
  and consents), and explicitly all tenants for operators. Operator calls
  that list or change tenants are audited, and so are attempts on unknown ones;
  other refusals change nothing and are not.
- **Facts about a person belong to no tenant.** They carry the reserved platform
  tenant id (all zeros), so every row and event still has a `tenant_id`.
- **Audit entries are events** (`vivara.audit.entry.v1`) written through the
  outbox in the transaction of the change. The audit service only consumes them.
- **Invitations**: the link holds the tenant, the invitation and a random secret;
  only its hash is stored. Accepting needs the link and an account whose
  verified email matches. The mail is sent inside the transaction, so a failed
  delivery leaves no invitation; the secret never reaches a table or topic.
- **Self-registration is open** in Keycloak with a verified email. An account
  without a membership can do nothing but accept an invitation.

## Alternatives considered

- A Keycloak plugin that asks the tenant service while it issues a token: always
  fresh, but nobody can log in while that service is down.
- Looking memberships up on every request: a synchronous dependency for all.
- Operators as a role in the same realm: one mistake in a mapper would make a
  customer an operator.

## Consequences

The tenant service holds a Keycloak client that can edit users of the customer
realm, which would be enough to take over an account. Its secret stays in the
namespaces of the database, Keycloak and the service, the service uses it for these attributes only, and the operator realm
is out of its reach. A plugin that offers just this one operation would narrow
it; reconsider before real users arrive. If a write to Keycloak
times out and still lands seconds later, after the same person was removed, the
old claims stay until their next change; the tenant service refuses them, others
do not. Reconcile accounts with memberships before real users arrive. The active tenant belongs to the person, not the browser: switching on
one device switches the others at their next token.
