import type { Page } from '@playwright/test'

const realms = 'https://auth.vivara.localhost/realms'
const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url')

export interface Sent {
  traceparents: string[]
  tokenRequests: string[]
  spans: { authorization: string | undefined; body: string }[]
}

export const NORTH = '0193e0a0-0000-7000-8000-000000000001'
export const SOUTH = '0193e0a0-0000-7000-8000-000000000002'

/** What the services know about the person; Keycloak puts the active tenant in new tokens. */
export interface Tenancy {
  active: string | undefined
  agreed: boolean
  /** What the person may do, instead of what an administrator may. */
  perms?: string[]
}

/** Plays Keycloak: a login page with one button, a session, codes and tokens. */
export async function fakeKeycloak(page: Page, sent: Sent, tenancy: Tenancy, realm = 'vivara') {
  const issuer = `${realms}/${realm}`
  let session = false
  await page.route(`${issuer}/**`, async (route) => {
    const url = new URL(route.request().url())
    const answer = (query: Record<string, string>) => {
      const target = new URL(url.searchParams.get('redirect_uri') ?? '')
      target.search = new URLSearchParams({
        state: url.searchParams.get('state') ?? '',
        ...query,
      }).toString()
      return target.href
    }
    const html = (body: string) => route.fulfill({ contentType: 'text/html', body })

    if (url.pathname.endsWith('/.well-known/openid-configuration')) {
      await route.fulfill({
        headers: cors,
        json: {
          issuer,
          authorization_endpoint: `${issuer}/auth`,
          token_endpoint: `${issuer}/token`,
          end_session_endpoint: `${issuer}/logout`,
        },
      })
    } else if (url.pathname.endsWith('/auth')) {
      const code = answer({ code: 'one-time-code' })
      if (url.searchParams.get('prompt') === 'none') {
        const target = session ? code : answer({ error: 'login_required' })
        await html(`<script>location.replace(${JSON.stringify(target)})</script>`)
      } else {
        session = true
        await html(`<a href="${code.replaceAll('&', '&amp;')}">Log in as demo</a>`)
      }
    } else if (url.pathname.endsWith('/token')) {
      sent.tokenRequests.push(route.request().postData() ?? '')
      const now = Math.floor(Date.now() / 1000)
      const claims = {
        iss: issuer,
        aud: `${realm}-web`,
        sub: '0194d3f0-0000-7000-8000-00000000000a',
        iat: now,
        exp: now + 300,
        name: 'Demo Owner',
        given_name: 'Demo',
        email: 'demo@vivara.example',
        ...(tenancy.active && {
          tid: tenancy.active,
          perms:
            tenancy.perms ??
            (tenancy.active === NORTH ? ['members:read', 'members:invite', 'members:manage'] : []),
        }),
      }
      await route.fulfill({
        headers: cors,
        json: {
          access_token: 'access-token-of-demo',
          token_type: 'Bearer',
          expires_in: 300,
          id_token: `${encode({ alg: 'none' })}.${encode(claims)}.x`,
        },
      })
    } else {
      await html('Signed out')
    }
  })
}

/** Plays the reference service and the trace endpoint of the gateway. */
export async function fakeApi(page: Page, sent: Sent, names: string[] = []) {
  const items = names.map((name, i) => ({
    id: `0194d3f0-0000-7000-8000-${String(i).padStart(12, '0')}`,
    name,
    registeredAt: new Date(Date.UTC(2026, 11, 21, 9, 30) - i * 5_400_000).toISOString(),
  }))
  await page.route('**/api/reference/v1/items*', async (route) => {
    const request = route.request()
    sent.traceparents.push((await request.headerValue('traceparent')) ?? '')
    if ((await request.headerValue('authorization')) !== 'Bearer access-token-of-demo') {
      await route.fulfill({ status: 401 })
    } else if (request.method() === 'POST') {
      const { name } = request.postDataJSON() as { name: string }
      const id = crypto.randomUUID()
      items.unshift({ id, name, registeredAt: '2026-12-21T11:05:00Z' })
      await route.fulfill({ status: 201, json: { id } })
    } else {
      await route.fulfill({ json: { items, next: null } })
    }
  })
  await page.route('**/otlp/v1/traces', async (route) => {
    sent.spans.push({
      authorization: await route
        .request()
        .headerValue('authorization')
        .then((v) => v ?? undefined),
      body: route.request().postData() ?? '',
    })
    await route.fulfill({ json: {} })
  })
}

/** Plays the identity and the tenant service. */
export async function fakeTenancy(page: Page, tenancy: Tenancy) {
  await page.route('**/api/identity/v1/me**', async (route) => {
    if (route.request().url().includes('/consents/')) {
      tenancy.agreed = true
      await route.fulfill({ status: 204 })
      return
    }
    const consents = ['TERMS', 'PRIVACY_POLICY', 'HEALTH_DATA', 'MARKETING'].map((purpose, i) => ({
      purpose,
      required: i < 2,
      currentVersion: 1,
      inForce: i < 2 && tenancy.agreed,
      decidedAt: null,
    }))
    await route.fulfill({ json: { id: '0194d3f0-0000-7000-8000-00000000000a', consents } })
  })

  const joinedAt = '2026-12-01T10:30:00Z'
  const tenant = { type: 'GYM', plan: 'STARTER', timeZone: 'Europe/Madrid', locale: 'es' }
  const usage = { used: 2, limit: 5 }
  const answers: Record<string, unknown> = {
    'GET /me/tenants': {
      items: [
        { id: NORTH, name: 'Gimnasio Norte', type: 'GYM', role: 'ADMIN' },
        { id: SOUTH, name: 'Clínica Sur', type: 'CLINIC', role: 'CLIENT' },
      ],
    },
    'GET /tenant': {
      ...tenant,
      id: NORTH,
      name: 'Gimnasio Norte',
      me: { memberId: 'm1', role: 'ADMIN', permissions: [] },
      staff: usage,
      clients: usage,
    },
    'GET /members': {
      items: [
        { id: 'm1', name: 'Demo Owner', email: 'demo@vivara.example', role: 'ADMIN', joinedAt },
        {
          id: 'm2',
          name: 'Evangelina Fernández de la Vega',
          email: 'evangelina.fernandez.de.la.vega@example.com',
          role: 'NUTRITIONIST',
          joinedAt,
        },
      ],
      next: null,
    },
    'GET /invitations': {
      items: [
        { id: 'i1', email: 'leo@example.com', role: 'COACH', expiresAt: '2026-12-29T10:00:00Z' },
      ],
      next: null,
    },
    'POST /invitations/accept': { tenantId: SOUTH, tenantName: 'Clínica Sur', role: 'CLIENT' },
    'GET /root/tenants': {
      items: [
        { ...tenant, id: NORTH, name: 'Gimnasio Norte', status: 'ACTIVE', createdAt: joinedAt },
      ],
      next: null,
    },
  }
  await page.route('**/api/tenant/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.replace('/api/tenant/v1', '')
    if (path === '/me/active-tenant') {
      tenancy.active = (request.postDataJSON() as { tenantId: string }).tenantId
      await route.fulfill({ status: 204 })
      return
    }
    const answer = answers[`${request.method()} ${path}`]
    await route.fulfill(answer ? { json: answer } : { status: 404 })
  })
}
