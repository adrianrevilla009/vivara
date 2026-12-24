# ADR 0018: Public API and webhooks

- Status: accepted
- Date: 2026-12-24
- Deciders: Claude Code (approval delegated by the owner)

## Context

Centres want their website, door or accounting to work with Vivara: plan classes, add people to them, give credits, and hear what
happens. A program is not a person: it has no consents, no diary and no browser. It must not get further than its centre allows, and
a program that runs wild must not slow others down. For webhooks it is the other way round: a centre tells us an address, and we call it from
inside our own network.

## Decision

- **A new service, `integration`,** owns keys and webhooks. It is a context of its own: what it knows is programs, not members or classes.
- **A key is a client in Keycloak.** The program gets tokens with the standard client credentials grant. Tokens live five minutes and
  have the tenant, the permissions of the key and the claim `key_of`. The secret is in Keycloak only. We write no code that checks secrets.
- **The same APIs, closed by default.** A token with `key_of` is refused by every operation, unless its handler has `@OpenToKeys`. The contract
  says the same with `x-api-key: true`, and a test in each service compares the two. So no new operation is open by accident, and
  nothing about health, notes, chats or payments of one person is open at all.
- **Limits at the gateway:** 120 requests a minute for all keys of one tenant, for each service and each gateway pod. The gateway counts by a header
  that it makes from the checked token and removes from what callers send. People are not counted.
- **Webhooks from events.** The service reads the topics that the others publish anyway and makes one delivery for each webhook that listens.
  Every message is signed as in [Standard Webhooks](https://www.standardwebhooks.com): `webhook-id`, `webhook-timestamp` and an HMAC in
  `webhook-signature`, so receivers can use existing libraries.
- **At least once.** Seven attempts over about a day. The id of the event stays the same, and `revision` says which of two messages is newer.
  A webhook that fails for three days is switched off until an administrator looks.
- **Addresses are not trusted.** Only `https` on its usual port. We look the name up ourselves, refuse every address that is not public,
  and connect to exactly the one that was checked. Redirects are not followed, and answers are not shown. A network policy says the same again.
- **Messages carry ids, no names.** A tool that may read members asks for them.
- **One description** for developers: `web/scripts/public-api.mjs` takes the open operations out of the contracts and the app serves
  them as `/openapi.json`. Nothing is written twice.

## Alternatives considered

- Own keys in a header, with hashes in our database: a second way to sign in that every service and the gateway would have to know.
- Keys that act as the person who made them: they would open that person's diary, and stop when the person leaves.
- A separate API for programs: two contracts for the same thing.
- A global limit with Redis: exact across gateway pods, but one more thing to run. Locally there is one pod.
- Webhooks sent by each service: the signing, the retries and the checks of addresses four times.

## Consequences

- A new operation for keys needs three things: the marker in the contract, `@OpenToKeys`, and a permission that keys can have.
- A removed key can work for up to five more minutes with a token that it already has.
- The secret of a webhook has to be readable for us, because we sign with it. It is in the database of the service, behind row-level
  security, and is never shown again.
- While a tenant is suspended its keys open nothing and its webhooks wait. What is older than seven days by then is not sent.
- `integration` may manage every client of the realm, because Keycloak has no smaller role for it. Whoever takes over its pod can make keys
  for any tenant. A network policy limits what the pod reaches. Before real users: fine-grained permissions of Keycloak.
- The audit trail names a key as the actor, by the claim `key_id`, so a centre sees which program did what.
