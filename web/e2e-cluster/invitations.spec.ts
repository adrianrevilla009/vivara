import { writeFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { claimsOf, join, linkFor, tokenOf } from './people'

const {
  OPERATOR_PASSWORD = '',
  PERSON_PASSWORD: password = '',
  PEOPLE_FILE = '',
  TENANT_DIRECT = '',
  AUDIT_DIRECT = '',
  IDENTITY_DIRECT = '',
} = process.env
const app = 'https://app.vivara.localhost'

interface Entry {
  action: string
  actor: { type: string; id: string }
  target: { type: string; id: string }
}

// Phase 2 exit gate: an operator creates a tenant, its administrator joins by
// email and invites a client, who joins too. Every token opens its own side only.
test('from an operator to a client, by invitations', async ({ browser }) => {
  test.setTimeout(300_000)
  const run = crypto.randomUUID().slice(0, 8)
  const tenantName = `Gimnasio ${run}`
  const ana = { email: `ana-${run}@example.com`, name: 'Ana', password }
  const leo = { email: `leo-${run}@example.com`, name: 'Leo', password }

  const office = await browser.newContext()
  const root = await office.newPage()
  const listed = root.waitForRequest((request) => request.url().endsWith('/v1/root/tenants'))
  await root.goto('/root/')
  await root.getByRole('button', { name: 'Sign in' }).click()
  await root.getByLabel('Username or email').fill('operator')
  await root.getByRole('textbox', { name: 'Password' }).fill(OPERATOR_PASSWORD)
  await root.getByRole('button', { name: 'Sign In' }).click()
  const operator = (await (await listed).headerValue('authorization')) ?? ''
  await root.getByLabel('Name', { exact: true }).fill(tenantName)
  await root.getByLabel('Email of the first administrator').first().fill(ana.email)
  await root.getByRole('button', { name: 'Create tenant' }).click()
  await expect(root.getByRole('button', { name: `Suspend ${tenantName}` })).toBeVisible()

  const centre = await browser.newContext()
  const admin = await join(centre, ana)
  await expect(admin.getByRole('button', { name: new RegExp(tenantName) })).toBeVisible()
  await admin.getByRole('link', { name: 'People' }).click()
  await admin.getByLabel('Email address').fill(leo.email)
  await admin.getByRole('button', { name: 'Send invitation' }).click()
  await expect(admin.getByText(`on its way to ${leo.email}`)).toBeVisible()

  const home = await browser.newContext()
  const client = await join(home, leo)
  await expect(client.getByRole('link', { name: 'People' })).toHaveCount(0)
  await admin.reload()
  await expect(admin.getByText(leo.email).first()).toBeVisible()
  await expect(admin.getByText('No open invitations.')).toBeVisible()

  const adminToken = await tokenOf(admin)
  const clientToken = await tokenOf(client)
  const adminClaims = claimsOf(adminToken)
  const clientClaims = claimsOf(clientToken)
  const tenant = adminClaims.tid as string
  expect(tenant).toMatch(/^[0-9a-f-]{36}$/)
  expect(adminClaims).toMatchObject({ role: 'ADMIN', tz: 'Europe/Madrid', locale: 'es' })
  expect(adminClaims.perms).toEqual(expect.arrayContaining(['members:manage', 'audit:read']))
  expect(clientClaims).toMatchObject({ tid: tenant, role: 'CLIENT' })
  expect(clientClaims.perms ?? []).not.toContain('members:read')

  // Every step is in the audit log of the tenant, with who did it.
  const { request } = home
  const read = (url: string, authorization?: string) =>
    request.get(url, { headers: authorization ? { authorization } : {}, maxRedirects: 0 })
  await expect(async () => {
    const answer = await read(`${app}/api/audit/v1/entries`, adminToken)
    expect(answer.status()).toBe(200)
    const { items } = (await answer.json()) as { items: Entry[] }
    const trail = items.map(({ action, actor }) => `${action} ${actor.type}`)
    expect(trail).toEqual(
      expect.arrayContaining([
        'tenant.created OPERATOR',
        'invitation.sent OPERATOR',
        'invitation.sent USER',
        'member.joined USER',
      ]),
    )
    const joined = items.filter(({ action }) => action === 'member.joined')
    expect(joined.map(({ actor }) => actor.id).sort()).toEqual(
      [adminClaims.sub, clientClaims.sub].sort(),
    )
  }).toPass({ timeout: 60_000 })

  // The wrong side of the gateway, and of the services behind it.
  const refusals: [string, string | undefined, number][] = [
    [`${app}/api/tenant/v1/root/tenants`, undefined, 401],
    [`${app}/api/tenant/v1/root/tenants`, adminToken, 401],
    [`${app}/api/tenant/v1/members`, undefined, 401],
    [`${app}/api/tenant/v1/members`, operator, 401],
    [`${app}/api/tenant/v1/members`, clientToken, 403],
    [`${app}/api/identity/v1/me`, operator, 401],
    [`${app}/api/audit/v1/entries`, clientToken, 403],
    [`${app}/api/audit/v1/entries`, operator, 401],
    [`${app}/api/audit/v1/root/entries?tenant=${tenant}`, adminToken, 401],
    [`${TENANT_DIRECT}/v1/root/tenants`, undefined, 401],
    [`${TENANT_DIRECT}/v1/root/tenants`, adminToken, 401],
    [`${TENANT_DIRECT}/v1/members`, undefined, 401],
    [`${TENANT_DIRECT}/v1/members`, operator, 401],
    [`${TENANT_DIRECT}/v1/members`, clientToken, 403],
    [`${AUDIT_DIRECT}/v1/entries`, undefined, 401],
    [`${AUDIT_DIRECT}/v1/entries`, operator, 401],
    [`${AUDIT_DIRECT}/v1/root/entries?tenant=${tenant}`, adminToken, 401],
    [`${IDENTITY_DIRECT}/v1/me`, undefined, 401],
    [`${IDENTITY_DIRECT}/v1/me`, operator, 401],
  ]
  for (const [url, token, status] of refusals) {
    expect((await read(url, token)).status(), url).toBe(status)
  }
  // The same tokens do open their own side, so the refusals above are about the side.
  expect((await read(`${TENANT_DIRECT}/v1/members`, adminToken)).status()).toBe(200)
  expect((await read(`${TENANT_DIRECT}/v1/root/tenants`, operator)).status()).toBe(200)

  // An invitation works once, and only for its address.
  const used = await linkFor(request, ana.email, /https:\/\/app\.\S+\/join#\S+/)
  const again = await request.post(`${app}/api/tenant/v1/invitations/accept`, {
    headers: { authorization: clientToken },
    data: { token: used.split('#')[1] },
  })
  expect(again.ok()).toBe(false)

  writeFileSync(PEOPLE_FILE, JSON.stringify({ email: ana.email, tenant }))
})
