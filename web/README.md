# Web app

React and TypeScript on Vite, shadcn/ui with Tailwind CSS, React Router,
TanStack Query, i18next (English and Spanish). Decisions: [ADR 0009](../docs/adr/0009-web-app.md).

| Folder                               | Holds                                                                                                 |
| ------------------------------------ | ----------------------------------------------------------------------------------------------------- |
| `src/api`                            | Client of the APIs; its types are generated from `contracts/openapi` on every build                   |
| `src/tenancy`                        | The active tenant, required consents; both stand before the pages                                     |
| `src/auth`                           | Login with Keycloak (PKCE), tokens in memory only                                                     |
| `src/offline`                        | The diary on the device: kept days, changes that wait ([ADR 0019](../docs/adr/0019-offline-diary.md)) |
| `src/telemetry`                      | One span per API call, sent through the gateway                                                       |
| `src/i18n`                           | Texts; the compiler checks the keys, a test that both languages have them                             |
| `src/styles.css`                     | The theme ("Soft Horizon"): colours, type and shapes for light and dark                               |
| `src/components/ui`                  | shadcn/ui components, copied and ours to change                                                       |
| `src/components/layout`, `src/pages` | The shell and its pages                                                                               |

## Work on it

- `npm ci && npm run dev`, then open <http://localhost:5173>. API calls go to
  the local cluster; to sign in from this address, add
  `http://localhost:5173/*` to the redirect URIs and `http://localhost:5173` to the
  web origins of `vivara-web` in Keycloak's console (local change, not in Git).
- `task web:check` runs everything the pipeline runs. The browser tests need
  Chromium once: `npx playwright install chromium`.
- On the cluster: `task stack:up -- web`, then <https://app.vivara.localhost>.
  The user is `demo`; its password is in the secret `keycloak-demo`
  (namespace `vivara-keycloak`). It belongs to no real tenant and is for the items
  page; for tenants and people follow the [learning note](../docs/learning/phase-2.md#try-it-locally).
- `/root/` is the operator console: its own bundle, layout and login (realm
  `vivara-root`, user `operator`, password in the secret `keycloak-operator`).
- What a page shows by permission is for convenience; the services decide.
- `config.json` and `nginx.conf` come from [`deploy/components/web`](../deploy/components/web),
  so one image serves every environment.
