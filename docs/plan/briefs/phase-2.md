# Phase 2 briefs

## Step 2.2: shared libraries

Goal: services can ask who is calling, what they may do, and record it.

Acceptance criteria:
1. `RequestContext` carries the permissions of the token; a missing one is a 403.
2. A controller can take the signed-in person when the token names no tenant.
3. Paths under `/v1/root/` accept operator tokens only, and no other path does.
4. A transaction can be bound to a person or, explicitly, to all tenants; row-level
   security decides what each sees.
5. `AuditTrail` writes who did what in the transaction of the change.

## Step 2.3: audit service

Goal: an immutable record of who did what.

Acceptance criteria:
1. Every audit event is stored once; a redelivery changes nothing.
2. The database refuses to update, delete or truncate entries.
3. `GET /v1/entries` needs `audit:read` and shows one tenant; operators read any
   tenant under `/v1/root/entries`, and each such read is itself recorded.

## Step 2.4: tenants, plans and the operator API

Acceptance criteria:
1. An operator creates a tenant (name, type, plan, time zone, locale, email of
   its first admin), lists, suspends, reactivates and changes its plan.
2. Each change publishes its event and an audit entry in one transaction.
3. A tenant token is refused on operator paths.

## Step 2.5: members, roles and invitations

Acceptance criteria:
1. A member with `members:invite` invites an email address with a role; the
   link arrives by email, expires after seven days and works once.
2. Only a person whose verified email address matches can accept.
3. The plan's limits hold, also under concurrent acceptance.
4. Roles can be changed and members removed or leave; the last admin cannot go.
5. Tenant isolation: another tenant sees and changes nothing, proved through
   the API and against the tables.

## Step 2.6: active tenant and token claims

Acceptance criteria:
1. A person lists their tenants and switches; the next token carries the
   tenant, role and permissions.
2. Removal, a role change or a suspension reaches Keycloak through events, with
   retries when it is down.

## Step 2.7: identity service

Acceptance criteria:
1. The first call of a signed-in person registers them once (`UserRegistered`).
2. Consents are versioned, append only, can be granted and withdrawn, and are
   visible to their owner only (row-level security by person).

## Step 2.8: Keycloak and gateway

Acceptance criteria:
1. Accounts survive a restart of Keycloak.
2. Operators have their own realm; the gateway refuses a token of the wrong
   realm on either side before a service sees it.

## Step 2.9: web app

Acceptance criteria:
1. Switch tenant, accept an invitation, manage members and invitations, give
   consents; operators sign in separately to list, create and suspend tenants.
2. English and Spanish, no axe violations, keyboard usable.

## Step 2.10: exit gate

Acceptance criteria:
1. On k3d: an operator creates a tenant, its admin accepts by email, invites a
   client who registers and accepts; tokens carry the right claims; the audit
   log shows each step.
2. A tenant token, an operator token and no token are each tried on the wrong
   side of the gateway and directly against the service.
