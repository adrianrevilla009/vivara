# ADR 0021: Preview in a codespace

- Status: accepted
- Date: 2026-12-25
- Deciders: the owner (free, without a credit card, place left to Claude), Claude Code (the rest)

## Context

The owner wants to try Vivara while away from their computer, with a phone, at no cost and without giving a credit card. The plan's
free server at Oracle asks for a card. Small free hosts are too small for Kafka, Keycloak and the services.

## Decision

- **GitHub Codespaces**, with the account that exists: 4 cores, 16 GB, and 120 core hours a month for free, which is about 30 hours of this
  size. Without a payment method GitHub blocks further use and charges nothing.
- **The same cluster as at home**: k3d in the dev container, `stack.sh` and a profile `preview`. There is no second way to deploy.
- **One public address.** Each forwarded port has an address of its own that asks for a GitHub session. A page cannot sign in at a second one in the
  background, so the app, Keycloak and the payment pages share the address of port 8080. A small nginx in front sends each path to the
  route of the gateway. `stack.sh` writes the address into the manifests when `VIVARA_PUBLIC_URL` is set, and changes nothing without it.
- **Ports stay private**, and everything listens on the loopback interface only. So the start page may show the password of the demo account,
  which is random for each codespace. Scripts of the app cannot read that page. The operator's password is only in the terminal.
- **A centre from the start**, made through the public API the way people do it. Consents are left to the person.
- **Off**: observability, GitOps and signature checks, backups and the loader of food databases. Appointments work, but no sound or picture:
  their media needs a port that the tunnel does not carry.
- **CI starts the dev container** and uses it at phone size, also after a pause.

## Alternatives considered

- Oracle Always Free, Google Cloud, Azure: they ask for a credit card.
- Public ports: simpler, but everybody could reach a development setup.
- A tunnel service or a VPN app on the phone: one more account, and one more technology.

## Consequences

It is a place to try things, not a server: it stops after half an hour without use, and GitHub deletes it after 30 days without use. Manifests
with a new kind of local address need a look at the replacement in `stack.sh`; a test finds those that are left.
