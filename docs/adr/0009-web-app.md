# ADR 0009: Web app shell

- Status: accepted
- Date: 2026-12-22
- Deciders: Claude Code (approval delegated by the owner)

## Context

The plan chooses the stack (React, Vite, shadcn/ui, TanStack, i18next, a client
generated from OpenAPI) and several `@platform/*` frontend packages, and leaves
open how tokens, tracing and settings work in the browser.

## Decision

- **Tokens stay in memory.** Login is the authorization code flow with PKCE
  (`oidc-client-ts`). A reload asks Keycloak again through a hidden frame.
  A lint rule keeps `localStorage` and `sessionStorage` out of the code; only
  display preferences and the one-time login state may use them.
  Since phase 2 that state is in `localStorage`, so that a login goes on in the
  tab a "verify your email" link opens. It holds the PKCE verifier and the
  address to return to, which can include the secret of an invitation: that one
  works once and only for the invited address.
- **One origin.** The app, its APIs (`/api/<service>`) and the trace endpoint
  share `app.vivara.localhost`, so there is no CORS, and the content security
  policy allows scripts from that origin only.
- **Generated types, thin client**: `openapi-typescript` and `openapi-fetch`.
  The types are built from the contract each time and are not committed, so a
  breaking contract change fails the type check.
- **Tracing with the SDK alone**: a middleware of the client starts one span per
  call, named after the contract's path template, and sends `traceparent`. The
  automatic fetch instrumentation would name spans after real addresses.
- **Browser spans are not trusted**: the gateway asks for a token and limits the
  rate, and a collector pipeline of their own names them `web`.
- **Settings at run time**: `config.json` and `nginx.conf` are mounted by the
  deployment. nginx serves static files; a plain rolling update replaces it,
  because a canary would mix the files of two builds in one page.
- **One package for now.** The folders match the planned `@platform/*` packages;
  they become packages when a second app needs them.
- **Our own layout on shadcn/ui** in the style of `shadcn-admin` (sidebar, top
  bar), without copying the template: the shell needs about ten of its files.

## Alternatives considered

- A session cookie held by a backend-for-frontend: safer against scripts that
  run in the page, and worth another look when the BFF arrives. It needs a
  stateful service now.
- Tokens in browser storage: survive a reload, and any injected script can
  read them.
- A fully generated client (Orval, OpenAPI Generator): more generated code for
  the same types.

## Consequences

Browsers that block third-party cookies still allow the hidden frame, because
Keycloak and the app share the site. A deployment on two different sites would
need refresh tokens or the BFF.
