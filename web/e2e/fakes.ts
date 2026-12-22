import type { Page } from '@playwright/test'

const issuer = 'https://auth.vivara.localhost/realms/vivara'
const cors = { 'Access-Control-Allow-Origin': '*', 'Access-Control-Allow-Headers': '*' }
const encode = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url')

export interface Sent {
  traceparents: string[]
  tokenRequests: string[]
  spans: { authorization: string | undefined; body: string }[]
}

/** Plays Keycloak: a login page with one button, a session, codes and tokens. */
export async function fakeKeycloak(page: Page, sent: Sent) {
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
        aud: 'vivara-web',
        sub: '0194d3f0-0000-7000-8000-00000000000a',
        iat: now,
        exp: now + 300,
        name: 'Demo Owner',
        given_name: 'Demo',
        email: 'demo@vivara.example',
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
