# platform-security

Bearer tokens for Spring MVC services. Every request needs a signed, unexpired
token of the configured issuer and audience, except `vivara.security.public-paths`
(health probes by default). Set Spring's
`spring.security.oauth2.resourceserver.jwt.{issuer-uri,jwk-set-uri,audiences}`; a service
without an issuer or audience does not start.

A controller takes a `RequestContext` parameter to get the tenant (claim `tid`)
and the user (claim `sub`); a token without them is answered with 403. The
tenant is in the log context as `tenant_id`. Failures go to the MVC exception
handlers; `platform-errors` renders them. 503 means the signing keys could not
be fetched, 401 that the token is bad.

`context.require(Permission("invoices:read"))` answers 403 unless the token's
`perms` claim has it. A `SignedInPerson` parameter works without an active
tenant. Paths under `/v1/root/` are for platform operators: they accept only
tokens of `vivara.security.root.{issuer-uri,jwk-set-uri}` (nobody when unset) and take
an `Actor.Operator` parameter; every other path refuses operator tokens.

A token with the claim `key_of` belongs to a program that has a key of a tenant (see
[ADR 0018](../../docs/adr/0018-public-api-and-webhooks.md)). Every handler answers it with 403, unless the handler has
`@OpenToKeys`; the actor of its `RequestContext` is an `Actor.Key`
with the id of the claim `key_id`, which the page of the keys shows too.
