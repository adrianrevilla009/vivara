# Phase 2: Identity and tenancy

Exit gate: an end-to-end invitation journey; automated tests prove tenant
isolation including row-level security; token claims are verified at the
gateway and in the services.

Briefs: [`briefs/phase-2.md`](briefs/phase-2.md). Design:
[ADR 0010](../adr/0010-identity-and-tenancy.md).

## Steps

- [x] Step 2.1: phase plan and ADR 0010
- [x] Step 2.2: shared libraries: permissions, the signed-in person, operator
      access, the audit trail
- [x] Step 2.3: audit service
- [x] Step 2.4: tenant service: tenants, plans and the operator API
- [x] Step 2.5: tenant service: members, roles and invitations
- [x] Step 2.6: tenant service: active tenant and token claims
- [x] Step 2.7: identity service: people and consents
- [x] Step 2.8: Keycloak on PostgreSQL, operator realm, gateway rules
- [x] Step 2.9: web app: tenant switcher, invitations, members, operator console
- [x] Step 2.10: end-to-end invitation journey and exit gate

## Exit gate

| Criterion | Evidence |
| --- | --- |
| End-to-end invitation journey | [`e2e` run](https://github.com/adrianrevilla009/vivara/actions/runs/51017448451), step "Invitations lead into a tenant, and tokens open nothing else": operator, administrator and client in browsers, with registration by email |
| Automated tests prove tenant isolation, including row-level security | Tests against PostgreSQL in `services/{tenant,audit,identity}/adapters-out`, with a role that cannot bypass the policies; they run in every `task gate` |
| Token claims are verified at the gateway and in the services | Same `e2e` step: tenant, operator and missing tokens on the wrong side of the gateway and directly against the tenant and audit services; the run of [#46](https://github.com/adrianrevilla009/vivara/pull/46/checks) adds the identity service |

## Left out on purpose

The feature catalog tags more with P2 than the roadmap row delivers. These wait
until a screen needs them and are not part of this exit gate: social login and
magic links, multi-factor setup, session list, profile with avatar and units,
the user's own time zone in the token, self-service sign-up of tenants and its
wizard, branding, locations, the client CRM, permission sets tuned per tenant,
assigning clients to staff, impersonation, export and erasure (phase 9).
