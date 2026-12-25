# Security review

A review of all services against the [OWASP API Security Top 10 (2023)](https://owasp.org/API-Security/editions/2023/en/0x11-t10/),
done on 2026-12-24 at the end of phase 9. It read the code, the contracts and the manifests. Nobody outside has tested
Vivara yet: before real users, let somebody who did not build it try to break it.

## The ten risks

| Risk | What stands in its way | Proof |
| --- | --- | --- |
| API1 Broken object level authorization | Each query names the tenant, and row-level security in PostgreSQL repeats it. MongoDB has no such rules, so all its queries go through one class that adds the tenant. Things of one person (diary, training, conversations, notes) are found by the person as well, and what belongs to others does not exist for the caller (404) | `StoresTest` of each service, `MongoTest` |
| API2 Broken authentication | Keycloak signs people in, with PKCE and tokens of five minutes. The services check signature, issuer and audience. Keys of programs are clients in Keycloak | `platform-security`, [ADR 0018](../adr/0018-public-api-and-webhooks.md) |
| API3 Broken object property level authorization | Requests and answers are types of their own, so nobody writes a field that is not in the contract, or reads one | contract tests of each service |
| API4 Unrestricted resource consumption | Limits at the gateway, pages of at most 100, one megabyte of JSON, and limits for what costs work or reaches others: see below | `ProblemExceptionHandlerTest`, tests named below |
| API5 Broken function level authorization | Every operation asks for a permission in the use case, not in the screen. Operators sign in to a realm of their own, and their operations refuse everybody else | tests of the use cases |
| API6 Unrestricted access to sensitive business flows | Bookings have strikes and a limit, photos a budget, invitations and appointments a number a day | `BookAppointmentsTest`, `MembersTest` |
| API7 Server side request forgery | Addresses of webhooks are looked up once, checked and used as checked; a network policy closes the rest | tests of `integration` |
| API8 Security misconfiguration | Policies of Kyverno, signed images, pods without root, headers of callers removed at the gateway, problems without details | `task stack:check`, `deploy/components/kyverno-policies` |
| API9 Improper inventory management | The contracts are the inventory: `/openapi.json` for programs is made from them, and a test compares them with the code | `BookingServiceTest`, `BillingServiceTest`, `TenantServiceTest` |
| API10 Unsafe consumption of APIs | Answers of Stripe, of the photo model and of food databases are checked like input of a person | tests of the adapters |

## Found and fixed

| Found | Weight | Now |
| --- | --- | --- |
| Keycloak believed the host name in a header of the caller, so a mail to reset a password could lead to somebody else's page | High | Keycloak has fixed addresses; its administration is not on the public route; the gateway removes such headers |
| A zip or watch file could keep an import busy without end | Medium | What is skipped counts as well, fields need a size, one file of a person and three of a pod at a time |
| JSON of any size was read into memory | Medium | One megabyte at most, also when the sender hides the length |
| One person could keep everybody else's photos waiting | Medium | One photo of a person at a time, a place in the row for ten seconds, pictures with more than 100 scans refused |
| People had no limit at the gateway, only programs | Medium | 600 requests a minute for each person and service |
| Inviting and revoking again and again filled a mailbox | Medium | Five mails a day to one address, 300 of one tenant |
| Booking and cancelling an appointment wrote to the professional each time | Low | 20 appointments a day |
| Many reports hid the ones that matter from who moderates | Low | 20 open reports of one person |
| The network policy that ADR 0018 names for webhooks did not exist | Low | `only-what-it-needs` in `deploy/components/integration` |

## Known and open

None of these lets one tenant or person see another. They have to be settled before real users come, and some of them are
the owner's to decide.

- **Operators sign in with a password alone.** They should need a second factor. It is a switch in Keycloak, and
  everybody who has the role needs a device for it.
- **The clients of `integration` and `tenant` in Keycloak may do more than they need.** Keycloak has no right for "only the
  clients that I made". The way out is its fine-grained admin permissions, or a small service between the two.
- **Staff can give credits to themselves.** The sale is in the audit trail with their name, but nobody is asked
  first. A centre may want a second person for it.
- **Mails for registration and new passwords** have only Keycloak's own protection and the limit of the gateway, none for each address.
- **Exports are written to a file in the pod** before they are sent, so many large ones at once can fill it. The pod is then replaced.
- **Kafka asks nobody for a password.** Every program in the cluster reaches it. Before others share the cluster: a login and
  rights for each topic.
- **Local stand-ins stay local.** Keycloak in development mode, Mailpit with a public route, and the services that play Stripe, a model
  and a receiver of webhooks have no place in a real environment.
- **Some queries of `training` read everything of a person** instead of pages. A person who logs for many years makes them slow, for themselves.
