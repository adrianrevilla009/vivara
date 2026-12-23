import { expect, type Page } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const at = '2026-12-01T10:30:00Z'
const pack = {
  id: uuid(1),
  name: 'Bono de temporada para clases de suelo pélvico y espalda',
  cents: 1_000_000,
  offer: { kind: 'PACK', credits: 500, validDays: 730 },
}
const membership = {
  id: uuid(2),
  name: 'Todo incluido',
  cents: 5900,
  offer: { kind: 'MEMBERSHIP', credits: null, validDays: null },
}
const invoice = {
  number: 'VIVARA-2026-0000001',
  cents: 1_000_000,
  status: 'PAID',
  issuedAt: at,
  page: 'https://pay.vivara.localhost/invoice/1',
  pdf: 'https://pay.vivara.localhost/invoice/1',
}
const credits = {
  balance: 498,
  unlimited: false,
  lots: [{ left: 498, expiresAt: '2028-12-01T10:30:00Z' }],
  lines: [
    { kind: 'SPEND', credits: -2, at },
    { kind: 'GRANT', credits: 500, at },
  ],
}
const eva = {
  id: uuid(30),
  personId: uuid(40),
  name: 'Ana Belén de la Concepción',
  email: 'ana@a-rather-long-company-name.example',
  role: 'CLIENT',
  joinedAt: at,
}

async function fakeBilling(page: Page) {
  const answers: Record<string, unknown> = {
    shop: { open: true, items: [pack, membership] },
    'me/credits': credits,
    'me/memberships': {
      items: [
        {
          id: uuid(3),
          name: membership.name,
          monthlyCredits: null,
          status: 'ACTIVE',
          ending: false,
          periodEnd: '2027-01-01T10:30:00Z',
        },
      ],
    },
    'me/invoices': { items: [invoice] },
    [`people/${eva.personId}/credits`]: credits,
    account: { state: 'INCOMPLETE' },
    plan: {
      plan: 'GROWTH',
      status: 'ACTIVE',
      ending: false,
      periodEnd: '2027-01-01T10:30:00Z',
      plans: [
        { name: 'STARTER', cents: 0 },
        { name: 'GROWTH', cents: 4900 },
        { name: 'UNLIMITED', cents: 12900 },
      ],
      invoices: [invoice],
    },
    purchases: {
      items: [{ ...pack, personId: eva.personId, at, state: 'PAID', refundable: true }],
      next: null,
    },
    reconciliations: {
      invoices: 3,
      cents: 15100,
      repaired: 1,
      findings: [{ invoice: 'in_1PqXyZaBcDeFgHiJkLmNoPqR', difference: 'AMOUNT' }],
    },
  }
  await page.route('**/api/billing/v1/**', (route) => {
    const answer = answers[new URL(route.request().url()).pathname.split('/v1/')[1] ?? '']
    return route.fulfill(answer ? { json: answer } : { status: 404 })
  })
  await page.route('**/api/tenant/v1/members?*', (route) =>
    route.fulfill({ json: { items: [eva], next: null } }),
  )
}

for (const scheme of ['light', 'dark'] as const) {
  test(`the screens about money are accessible and fit the screen (${scheme})`, async ({
    page,
    tenancy,
  }, info) => {
    test.setTimeout(90_000)
    tenancy.perms = ['billing:manage', 'credits:manage', 'members:read']
    await fakeBilling(page)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    const check = async (name: string) => {
      await expect(page.getByText('Loading…')).toHaveCount(0)
      expect(await violations(page), name).toEqual([])
      expect(await overflow(page), name).toBe(0)
      await page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true })
    }
    await page.goto('/shop')
    await signIn(page)
    await page.getByText('What came and went').click()
    await expect(page.getByText('Class booked')).toBeVisible()
    await check('shop')

    await page.goto('/credits')
    await page.getByLabel('Person, by name or email').fill('ana')
    await page.getByRole('button', { name: /^Ana/ }).click()
    await expect(page.getByText('498 credits').first()).toBeVisible()
    await check('credits')

    await page.goto('/billing')
    await page.getByRole('button', { name: 'Compare' }).click()
    await expect(page.getByText(/The amounts differ/)).toBeVisible()
    await check('billing')
  })
}
