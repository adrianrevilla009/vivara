import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test, vi } from 'vitest'
import { leaveTo } from '@/lib/leave'
import { booking, gymClass, member, start, uuid } from '@/test/booking'
import { json, noContent, problem } from '@/test/fakes'

vi.mock('@/lib/leave', () => ({ leaveTo: vi.fn() }))
beforeEach(() => {
  vi.mocked(leaveTo).mockClear()
})

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const confirm = async (name: string) => {
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name }))
}
const fill = async (label: string, text: string) => {
  const field = screen.getByLabelText(label)
  await userEvent.clear(field)
  await userEvent.type(field, text)
}
const credits = (balance: number, change = {}) => ({
  balance,
  unlimited: false,
  lots: balance > 0 ? [{ left: balance, expiresAt: '2027-03-01T10:00:00Z' }] : [],
  lines: [
    { kind: 'SPEND', credits: -2, at: '2026-12-02T10:00:00Z' },
    { kind: 'GRANT', credits: balance + 2, at: '2026-12-01T10:00:00Z' },
  ],
  ...change,
})
const pack = {
  id: uuid(1),
  name: 'Ten classes',
  cents: 7550,
  offer: { kind: 'PACK', credits: 10, validDays: 90 },
}
const free = {
  id: uuid(2),
  name: 'All in',
  cents: 5000,
  offer: { kind: 'MEMBERSHIP', credits: null, validDays: null },
}
const monthly = {
  id: uuid(3),
  name: 'Eight',
  cents: 4000,
  offer: { kind: 'MEMBERSHIP', credits: 8, validDays: null },
}
const invoice = {
  number: 'V-1',
  cents: 7550,
  status: 'PAID',
  issuedAt: '2026-12-01T10:00:00Z',
  page: 'https://pay.example/i/1',
  pdf: null,
}
const list = (...items: unknown[]) => json({ items })
const SHOP = 'GET /billing/v1/shop'
const CREDITS = 'GET /billing/v1/me/credits'
const MEMBERSHIPS = 'GET /billing/v1/me/memberships'
const INVOICES = 'GET /billing/v1/me/invoices'
const BUY = 'POST /billing/v1/purchases'

test('a pack is bought on the page of the provider, with one key for every attempt', async () => {
  let lost = true
  const { sent } = start('/shop', {
    [SHOP]: () => json({ open: true, items: [pack, free, monthly] }),
    [CREDITS]: () => json(credits(3)),
    [MEMBERSHIPS]: () => list(),
    [INVOICES]: () => list(invoice),
    [BUY]: () => {
      if (!lost) return json({ url: 'https://pay.example/c/1' }, 201)
      lost = false
      throw new TypeError('Failed to fetch')
    },
  })
  expect(await screen.findByText('3 credits')).toBeVisible()
  expect(screen.getByText('3 until Mar 1, 2027')).toBeVisible()
  expect(await screen.findByText('€75.50', { selector: 'p' })).toBeVisible()
  expect(screen.getByText('10 credits, good for 90 days')).toBeVisible()
  expect(screen.getByText('Every class, without counting')).toBeVisible()
  expect(screen.getByText('8 credits every month')).toBeVisible()
  expect(await screen.findByRole('link', { name: 'Show invoice V-1' })).toHaveAttribute(
    'href',
    'https://pay.example/i/1',
  )
  expect(screen.queryByRole('link', { name: /^PDF/ })).toBeNull()
  await click('Buy Ten classes')
  await vi.waitFor(
    () => {
      expect(leaveTo).toHaveBeenCalledExactlyOnceWith('https://pay.example/c/1')
    },
    { timeout: 5000 },
  )
  expect(sent().map(({ body }) => body)).toEqual([{ productId: uuid(1) }, { productId: uuid(1) }])
  expect(sent()[0]?.key).toBeTruthy()
  expect(sent()[0]?.key).toBe(sent()[1]?.key)
})

test('after a payment the credits appear by themselves', async () => {
  let asked = 0
  start('/shop?paid=yes', {
    [SHOP]: () => json({ open: true, items: [] }),
    [CREDITS]: () => json(credits((asked += 1) > 1 ? 10 : 0)),
    [MEMBERSHIPS]: () => list(),
    [INVOICES]: () => list(),
  })
  expect(await screen.findByText(/^Thank you/)).toBeVisible()
  expect(await screen.findByText('0 credits')).toBeVisible()
  expect(await screen.findByText('10 credits', undefined, { timeout: 5000 })).toBeVisible()
})

test('a membership is ended after a question, and says until when it holds', async () => {
  const mine = {
    id: uuid(4),
    name: 'All in',
    monthlyCredits: null,
    status: 'ACTIVE',
    ending: false,
    periodEnd: '2027-01-15T10:00:00Z',
  }
  let ending = false
  const { sent } = start('/shop', {
    [SHOP]: () => json({ open: false, items: [pack] }),
    [CREDITS]: () => json(credits(0, { unlimited: true, lines: [] })),
    [MEMBERSHIPS]: () =>
      list(
        { ...mine, ending },
        { ...mine, id: uuid(5), name: 'Late', status: 'PAST_DUE' },
        { ...mine, id: uuid(6), name: 'Gone', status: 'ENDED' },
      ),
    [INVOICES]: () => list(),
    [`DELETE /billing/v1/me/memberships/${uuid(4)}`]: () => {
      ending = true
      return noContent()
    },
  })
  expect(await screen.findByText('Unlimited classes')).toBeVisible()
  expect(await screen.findByText('Renews on Jan 15, 2027.')).toBeVisible()
  expect(screen.getByText(/^The last payment failed/)).toBeVisible()
  expect(screen.queryByText('Gone')).toBeNull()
  // The centre cannot be paid, so nothing can be bought.
  expect(await screen.findByText(/^Your centre cannot take payments yet/)).toBeVisible()
  expect(screen.queryByRole('button', { name: /^Buy/ })).toBeNull()
  await click('End All in')
  expect(screen.getByText('End All in? You keep it until Jan 15, 2027.')).toBeVisible()
  await confirm('End')
  expect(await screen.findByText('Ends on Jan 15, 2027.')).toBeVisible()
  expect(sent()).toHaveLength(1)
})

test('the desk gives credits to somebody', async () => {
  let balance = 1
  const { sent } = start(
    '/credits',
    {
      'GET /tenant/v1/members': () => json({ items: [member(1, 'Eva')], next: null }),
      [`GET /billing/v1/people/${uuid(201)}/credits`]: () => json(credits(balance)),
      [`POST /billing/v1/people/${uuid(201)}/credits`]: () => {
        balance += 5
        return noContent()
      },
    },
    ['credits:manage', 'members:read'],
  )
  await userEvent.type(await screen.findByLabelText('Person, by name or email'), 'ev')
  await click(/^Eva/)
  expect(await screen.findByText('1 credit')).toBeVisible()
  await click('Give')
  expect(await screen.findByText('A whole number from 1 to 500.')).toBeVisible()
  await fill('Credits', '5')
  await click('Give')
  expect(await screen.findByText('6 credits')).toBeVisible()
  expect(screen.getByText('Saved.')).toBeVisible()
  expect(sent().map(({ body }) => body)).toEqual([{ credits: 5, validDays: 90 }])
})

const plans = [
  { name: 'STARTER', cents: 0 },
  { name: 'GROWTH', cents: 4900 },
  { name: 'UNLIMITED', cents: 12900 },
]
const plan = (change: object = {}) => ({
  plan: 'STARTER',
  status: null,
  ending: false,
  periodEnd: null,
  plans,
  invoices: [],
  ...change,
})
const office = {
  [SHOP]: () => json({ open: true, items: [pack] }),
  'GET /billing/v1/account': () => json({ state: 'READY' }),
  'GET /billing/v1/plan': () => json(plan()),
  'GET /billing/v1/purchases': () => json({ items: [], next: null }),
  'GET /tenant/v1/members': () => json({ items: [member(1, 'Eva')], next: null }),
}
const admin = ['billing:manage', 'members:read']

test('an account is opened, and a product is added and taken off', async () => {
  const { sent } = start(
    '/billing',
    {
      ...office,
      'GET /billing/v1/account': () => json({ state: 'NONE' }),
      'POST /billing/v1/account/onboarding': () => json({ url: 'https://pay.example/onboard' }),
      'POST /billing/v1/products': () => json({ id: uuid(9) }, 201),
      [`DELETE /billing/v1/products/${uuid(1)}`]: noContent,
    },
    admin,
  )
  await click('Open an account')
  await vi.waitFor(() => {
    expect(leaveTo).toHaveBeenCalledWith('https://pay.example/onboard')
  })
  await click('Add')
  expect(await screen.findByText('A price from €0.50 to €10,000.00.')).toBeVisible()
  await fill('Name of the product', 'Pack')
  await fill('Price in euros', '19.999')
  await click('Add')
  expect(screen.getByText('A price from €0.50 to €10,000.00.')).toBeVisible()
  await fill('Price in euros', '19.99')
  await click('Add')
  expect(await screen.findByText('Saved.')).toBeVisible()
  await fill('Name of the product', 'Free')
  await userEvent.selectOptions(screen.getByLabelText('What it is'), 'UNLIMITED')
  await fill('Price a month, in euros', '50')
  await click('Add')
  await vi.waitFor(() => {
    expect(sent()).toHaveLength(3)
  })
  await click('Take off Ten classes')
  await confirm('Take off')
  await vi.waitFor(() => {
    expect(sent().at(-1)?.to).toMatch(/^DELETE/)
  })
  expect(sent().map(({ body }) => body)).toEqual([
    undefined,
    { name: 'Pack', cents: 1999, offer: { kind: 'PACK', credits: 10, validDays: 90 } },
    { name: 'Free', cents: 5000, offer: { kind: 'MEMBERSHIP', credits: null, validDays: null } },
    undefined,
  ])
})

test('news from the provider appears by itself after coming back', async () => {
  const states = ['INCOMPLETE', 'READY']
  const seen = [plan(), plan({ plan: 'GROWTH', status: 'ACTIVE' })]
  const next = <T,>(all: T[]) => (all.length > 1 ? all.shift() : all[0])
  start(
    '/billing?account=done&paid=yes',
    {
      ...office,
      'GET /billing/v1/account': () => json({ state: next(states) }),
      'GET /billing/v1/plan': () => json(next(seen)),
    },
    admin,
  )
  expect(await screen.findByText(/^Stripe still needs/)).toBeVisible()
  expect(
    await screen.findByText('Your centre can take payments.', undefined, { timeout: 5000 }),
  ).toBeVisible()
  expect(await screen.findByText(/is on Growth/, undefined, { timeout: 5000 })).toBeVisible()
})

test('a purchase is paid back, and a refusal says why', async () => {
  let answer = problem(503, 'billing.provider-away')
  const bought = { ...pack, personId: uuid(201), at: '2026-12-01T10:00:00Z', state: 'PAID' }
  let state = { state: 'PAID', refundable: true }
  start(
    '/billing',
    {
      ...office,
      'GET /billing/v1/purchases': () => json({ items: [{ ...bought, ...state }], next: null }),
      [`POST /billing/v1/purchases/${uuid(1)}/refund`]: () => answer,
    },
    admin,
  )
  await click('Pay back Ten classes of Eva')
  expect(screen.getByText(/^Pay €75.50 back to Eva/)).toBeVisible()
  await confirm('Pay back')
  expect(await screen.findByText(/provider does not answer/)).toBeVisible()
  answer = noContent()
  state = { state: 'REFUNDED', refundable: false }
  await click('Pay back Ten classes of Eva')
  await confirm('Pay back')
  expect(await screen.findByText(/· Paid back$/)).toBeVisible()
  expect(screen.queryByRole('button', { name: /^Pay back/ })).toBeNull()
})

test('the books are compared, and what differs is named', async () => {
  const { sent } = start(
    '/billing',
    {
      ...office,
      'POST /billing/v1/reconciliations': () =>
        json({
          invoices: 2,
          cents: 15100,
          repaired: 1,
          findings: [{ invoice: 'in_7', difference: 'AMOUNT' }],
        }),
    },
    admin,
  )
  await click('Compare')
  expect(await screen.findByText(/^2 paid invoices at Stripe, €151.00. 1 was/)).toBeVisible()
  expect(screen.getByText('in_7: The amounts differ')).toBeVisible()
  expect(screen.queryByText('Everything agrees.')).toBeNull()
  const { from, to } = sent()[0]?.body as { from: string; to: string }
  expect((Date.parse(to) - Date.parse(from)) / 86_400_000).toBe(31)
})

test('a plan is tried, changed and ended', async () => {
  let now: { status: string | null } = plan()
  const { sent } = start(
    '/billing',
    {
      ...office,
      'GET /billing/v1/plan': () => json(now),
      'POST /billing/v1/plan/changes': () =>
        json({ url: now.status ? null : 'https://pay.example/p' }),
      'DELETE /billing/v1/plan': () => {
        now = plan({ ...now, ending: true })
        return noContent()
      },
    },
    admin,
  )
  await click('Choose Growth')
  expect(screen.getByText(/^Try Growth for 14 days/)).toBeVisible()
  now = plan({ plan: 'GROWTH', status: 'ACTIVE', periodEnd: '2027-01-15T10:00:00Z' })
  await confirm('Choose')
  expect(await screen.findByText(/Renews on Jan 15, 2027/)).toBeVisible()
  expect(leaveTo).not.toHaveBeenCalled()
  expect(screen.queryByRole('button', { name: 'Choose Growth' })).toBeNull()
  await click('End the plan')
  await confirm('End the plan')
  expect(await screen.findByText(/Ends on Jan 15, 2027/)).toBeVisible()
  expect(sent().map(({ to, body }) => [to.split(' ')[0], body])).toEqual([
    ['POST', { plan: 'GROWTH' }],
    ['DELETE', undefined],
  ])
})

test.each([
  ['/billing', 'Sales and plan'],
  ['/credits', 'Credits'],
])('%s is not for everybody', async (path, title) => {
  start(path, {})
  expect(await screen.findByRole('heading', { level: 1, name: title })).toBeVisible()
  expect(screen.getByText(/allowed|may not|permission/i)).toBeVisible()
})

test('a place that costs credits is paid within moments, or says that they were not enough', async () => {
  const seen = [
    gymClass({ credits: 2, booking: booking({ status: 'PAYING' }) }),
    gymClass({ credits: 2, booking: booking({ status: 'DECLINED' }) }),
  ]
  start('/timetable', {
    'GET /booking/v1/classes': () => list(seen.length > 1 ? seen.shift() : seen[0]),
  })
  expect(await screen.findByText('Taking your credits…')).toBeVisible()
  expect(screen.getByText('2 credits')).toBeVisible()
  expect(screen.queryByRole('button', { name: /Yoga/ })).toBeNull()
  expect(
    await screen.findByText(/^Your credits were not enough/, undefined, { timeout: 4000 }),
  ).toBeVisible()
  expect(screen.getByRole('link', { name: 'Get credits' })).toHaveAttribute('href', '/shop')
  expect(screen.getByRole('button', { name: 'Book Yoga' })).toBeVisible()
})
