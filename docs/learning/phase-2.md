# Learning note: Phase 2, Identity and tenancy

## What was built

- The `tenant` service: tenants with plans and limits, members, roles,
  invitations by email, and the tenant a person works in now.
- The `identity` service: people and what they agreed to, as a record that only
  grows.
- The `audit` service: who did what to what, for tenants and for operators.
- Keycloak on PostgreSQL with self-registration, and a second realm for the
  people who run the platform.
- Web app: tenant switcher, invitation page, people, consents, operator console.
- A second end-to-end job in CI that plays the whole invitation journey.

## Concepts

- **Claims are a copy**: the token carries tenant, role and permissions, so
  services answer without asking anybody. A copy can be old for the life of a
  token, five minutes here, and longer while Keycloak cannot be updated. What must be exact, such as "the last administrator
  stays", is checked in the database.
- **Two realms**: an operator and a customer cannot be confused, because their
  tokens have different issuers and keys. A role in one shared realm would be
  one wrong check away from everything.
- **Secret in the fragment**: what follows `#` in a link never reaches a server
  or its log. The page reads it, removes it from the address and sends it in a
  request body.
- **Append-only evidence**: a trigger refuses changes to audit entries and
  consents, also from the service itself.
- **Idempotency and refusals**: a refused command keeps no answer, so the same
  key can succeed once the reason is gone.
- **Row-level security with several scopes**: tenant, person and "all tenants"
  are separate settings of the transaction; without any, there are no rows.

## What went wrong, and the lessons

- Switching tenants wrote to Keycloak while a suspension cleared the same
  account; the slower one won. The service now reads the membership again after
  writing. Two systems without a common transaction need a second look.
- The verification mail opens a new tab, where a login kept in the old tab's
  session storage cannot continue. Only thinking through a real mail program
  showed it; the end-to-end test now opens a new tab too.
- A switch in one tab left the member list of the last tenant on the screen of
  another. Anything cached per tenant must go when the tenant changes, however
  the news arrives.
- UUIDv7 does not order two ids of the same millisecond. Where "latest"
  matters, the table has a sequence.
- Playing the journey against the real services on one machine took seconds per
  try; the pipeline takes a quarter of an hour or more. Rehearse first.

## Try it locally

```bash
task cluster:reset
task stack:profile -- min
task stack:up -- otel-collector
task stack:up -- audit
task stack:up -- web      # brings the tenant and identity services along
kubectl --context k3d-vivara -n vivara-keycloak get secret keycloak-operator \
  -o jsonpath='{.data.password}' | base64 -d
```

1. Open <https://app.vivara.localhost/root/>, sign in as `operator` and create a
   tenant with any email address as its first administrator.
2. Open the mail at <https://mail.vivara.localhost>, follow the link and
   register. The verification mail arrives in the same place.
3. Invite a client from "People" and join with another browser profile.
