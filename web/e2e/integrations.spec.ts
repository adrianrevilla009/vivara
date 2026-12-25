import { expect } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const createdAt = '2026-12-01T10:30:00Z'
const webhook = {
  id: uuid(2),
  url: `https://hooks.example.com/${'a-very-long-path/'.repeat(8)}`,
  events: ['member.changed', 'booking.changed', 'appointment.changed'],
  createdAt,
  failingSince: createdAt,
  on: false,
}
const permissions = ['members:read', 'classes:manage', 'bookings:manage', 'credits:manage']
const answers: Record<string, object> = {
  'GET api-keys': { items: [{ id: uuid(1), name: 'Web del centro', permissions, createdAt }] },
  'GET webhooks': { items: [webhook] },
  [`GET webhooks/${uuid(2)}/deliveries`]: {
    items: ['PENDING', 'ARRIVED', 'FAILED'].map((state, n) => ({
      id: uuid(10 + n),
      eventId: uuid(20 + n),
      event: 'booking.changed',
      state,
      attempts: n,
      outcome: n ? 'HTTP 500' : null,
      createdAt,
      nextAt: null,
    })),
  },
  'POST api-keys': { id: uuid(3), clientId: `key-${uuid(3)}`, clientSecret: 'x'.repeat(64) },
}

test('keys and webhooks fit a phone in Spanish and can be used by everyone', async ({
  page,
  tenancy,
}) => {
  tenancy.perms = ['integrations:manage']
  await page.route('**/api/integration/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname.split('/v1/')[1] ?? ''
    const answer = answers[`${route.request().method()} ${path}`]
    await route.fulfill(answer ? { json: answer } : { status: 404 })
  })
  await page.setViewportSize({ width: 320, height: 800 })
  await page.emulateMedia({ colorScheme: 'dark' })
  await page.goto('/integrations')
  await signIn(page)

  await page.getByRole('button', { name: /^(Sent messages to|Mensajes enviados a)/ }).click()
  await expect(page.getByText(/^(Given up|Abandonado)$/)).toBeVisible()
  await page.getByLabel(/^(What is it for|¿Para qué es)\?$/).fill('Contabilidad')
  await page.getByRole('checkbox').first().check()
  await page.getByRole('button', { name: /^(Create the key|Crear la clave)$/ }).click()

  await expect(page.getByText(`key-${uuid(3)}`)).toBeVisible()
  expect(await violations(page)).toEqual([])
  expect(await overflow(page)).toBe(0)
})

test('the description of the API is there for everyone', async ({ request }) => {
  const api = (await (await request.get('/openapi.json')).json()) as {
    paths: Record<string, object>
    webhooks: Record<string, object>
  }

  expect(Object.keys(api.paths)).toContain('/api/booking/v1/classes')
  expect(Object.keys(api.paths)).not.toContain('/api/integration/v1/api-keys')
  expect(Object.keys(api.webhooks)).toHaveLength(3)
})
