import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { App } from '@/app'
import { today } from '@/lib/dates'
import { open, resumed, TENANT } from '@/test/app'
import { device, noDevice } from '@/test/device'
import { json, me, noContent, problem, stubRoutes } from '@/test/fakes'
import { day, entry, start, uuid } from '@/test/nutrition'
import type { Change, Kept } from './changes'

const OWNER = `1 ${TENANT}`
const DAY = `GET /nutrition/v1/diary/${today()}`
const ENTRIES = `POST /nutrition/v1/diary/${today()}/entries`
const COPIES = `POST /nutrition/v1/diary/${today()}/copies`
const now = day({ date: today(), entries: [entry()], totals: { energyKcal: 150 } })
const kept = (...changes: Change[]): Kept => ({ owner: OWNER, days: { [today()]: now }, changes })
const waits: Change = {
  key: 'the-first-key',
  date: today(),
  tried: false,
  kind: 'log',
  body: { meal: 'LUNCH', food: { id: uuid(1), amount: 100 } },
  entry: entry({ id: 'own', meal: 'LUNCH', name: 'Soup', amount: 100 }),
}
const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const confirm = async (name: string) => {
  const question = within(await screen.findByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name }))
}
const lost = () => Promise.reject(new TypeError('Failed to fetch'))

/** Opens the app where nothing answers. */
function basement(path = '/') {
  stubRoutes({ [DAY]: lost, [ENTRIES]: lost, [COPIES]: lost })
  vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
  const manager = open(path)
  vi.spyOn(manager, 'signinSilent').mockRejectedValue(new TypeError('Failed to fetch'))
  render(<App userManager={manager} />)
}

afterEach(() => {
  noDevice()
  vi.restoreAllMocks()
})

test('the diary is kept only after somebody asks for it, and goes when they want', async () => {
  const { stored, told } = await device()
  start('/diary', { [DAY]: () => json(now) })

  expect(await screen.findByText('Milk')).toBeVisible()
  expect(stored()).toBeUndefined()
  await click('Keep the diary on this device')
  expect(await screen.findByText(/This device keeps the last seven days/)).toBeVisible()
  await vi.waitFor(() => {
    expect(stored()).toMatchObject({ owner: OWNER, days: { [today()]: now } })
  })
  expect(told()).toContain('keep')

  await click('Stop keeping it')
  await confirm('Stop keeping it')
  expect(await screen.findByRole('button', { name: 'Keep the diary on this device' })).toBeVisible()
  expect(stored()).toBeUndefined()
  expect(told()).toContain('forget')
})

test('without a connection the diary opens, and foods of the last days can be logged', async () => {
  const { stored } = await device(kept())
  basement()

  expect(await screen.findByText(/There is no connection/)).toBeVisible()
  await userEvent.click(await screen.findByRole('link', { name: 'Add to Lunch' }))
  await click('Add Milk')
  const amount = screen.getByRole('textbox', { name: 'Amount (ml)' })
  await userEvent.clear(amount)
  await userEvent.type(amount, '500')
  await click('Add to diary')

  expect(await screen.findByText('Casa · 500 ml · waits')).toBeVisible()
  expect(screen.getByText(/1 change waits to be sent/)).toBeVisible()
  expect(screen.getByText('450 kcal')).toBeVisible()
  expect(stored()?.changes).toMatchObject([
    { kind: 'log', tried: false, body: { meal: 'LUNCH', food: { id: uuid(1), amount: 500 } } },
  ])
})

test('an entry can be changed and removed without a connection', async () => {
  const { stored } = await device(kept())
  basement(`/diary/${today()}`)

  await click('Change Milk')
  await userEvent.selectOptions(screen.getByLabelText('Meal'), 'DINNER')
  await click('Save')
  await vi.waitFor(() => {
    expect(stored()?.changes).toMatchObject([
      { kind: 'change', id: uuid(10), body: { meal: 'DINNER', amount: 250 } },
    ])
  })
  await click('Remove Milk')
  await vi.waitFor(() => {
    expect(screen.queryByText('Milk')).toBeNull()
  })
  expect(stored()?.changes).toMatchObject([{ kind: 'remove', id: uuid(10) }])
})

test('what waited is sent once, in order, when the connection is back', async () => {
  const removal: Change = {
    ...{ key: 'the-second-key', date: today(), tried: true },
    ...{ kind: 'remove', id: uuid(10), entry: entry() },
  }
  const { stored } = await device(kept(waits, removal))
  const sent = start('/diary', {
    [DAY]: () => json(now),
    [ENTRIES]: () => json({ id: uuid(20) }, 201),
    // An earlier attempt removed it already.
    [`DELETE /nutrition/v1/entries/${uuid(10)}`]: () => problem(404, 'platform.not-found'),
  })

  await vi.waitFor(() => {
    expect(stored()?.changes).toEqual([])
  })
  expect(sent()).toMatchObject([
    { to: ENTRIES, key: 'the-first-key', body: waits.body },
    { to: `DELETE /nutrition/v1/entries/${uuid(10)}` },
  ])
})

test('a service that is away keeps the change waiting, and later changes stand behind it', async () => {
  const { stored } = await device(kept(waits))
  start('/diary', {
    [DAY]: () => json(now),
    [ENTRIES]: () => problem(503, 'platform.unavailable'),
  })

  expect(await screen.findByText('Soup')).toBeVisible()
  await click('Remove Milk')
  await vi.waitFor(() => {
    expect(stored()?.changes).toMatchObject([
      { key: 'the-first-key', tried: true },
      { kind: 'remove', id: uuid(10) },
    ])
  })
  // Nobody knows whether it arrived, so it cannot change under way.
  await click('Remove Soup')
  expect(await screen.findByText(/This entry is on its way/)).toBeVisible()
})

test('the person decides about a change that is refused', async () => {
  const { stored } = await device(kept(waits))
  let isFull = true
  const sent = start('/diary', {
    [DAY]: () => json(now),
    [ENTRIES]: () => (isFull ? problem(422, 'platform.validation-failed') : json({ id: 'x' }, 201)),
  })

  const refused = within(
    await screen.findByRole('region', { name: 'Changes that did not go through' }),
  )
  expect(refused.getByText('Log Soup')).toBeVisible()
  isFull = false
  await userEvent.click(refused.getByRole('button', { name: 'Try again: Soup' }))
  await vi.waitFor(() => {
    expect(stored()?.changes).toEqual([])
  })
  const [first, second] = sent()
  expect(second?.key).not.toBe(first?.key)
})

test('a refused change can be discarded', async () => {
  const { stored } = await device(kept({ ...waits, refused: 'nutrition.day-full' }))
  start('/diary', { [DAY]: () => json(now) })

  await click('Discard: Soup')

  await vi.waitFor(() => {
    expect(stored()?.changes).toEqual([])
  })
})

test('a change whose answer was lost waits with the same key', async () => {
  const { stored } = await device(kept())
  const sent = start(`/diary/${today()}/add?meal=LUNCH`, {
    [DAY]: () => json(now),
    [ENTRIES]: lost,
  })

  await click('By hand')
  await userEvent.type(screen.getByRole('textbox', { name: /^Energy/ }), '90')
  await click('Add to diary')

  await vi.waitFor(() => {
    expect(stored()?.changes).toMatchObject([
      { kind: 'log', tried: true, body: { quick: { energyKcal: 90 } }, key: sent()[0]?.key },
    ])
  })
})

test('a meal of a kept day can be repeated', async () => {
  const { stored } = await device({
    ...kept(),
    days: { [today()]: day({ date: today() }), '2026-12-01': day() },
  })
  const yesterday = new Date(Date.now() - 86_400_000).toLocaleDateString('sv')
  const known = stored()
  if (known) known.days[yesterday] = day({ date: yesterday, entries: [entry()] })
  basement('/diary')

  await click('Repeat from the day before: Lunch')
  expect(await screen.findByText(/There was nothing/)).toBeVisible()
  await click('Repeat from the day before: Breakfast')

  expect(await screen.findByText('Casa · 250 ml · waits')).toBeVisible()
  expect(stored()?.changes).toMatchObject([
    { kind: 'copy', body: { from: yesterday, meal: 'BREAKFAST' } },
  ])
  await click('Remove Milk')
  expect(await screen.findByText(/This entry is on its way/)).toBeVisible()
})

test.each([
  ['somebody else signs in', { ...kept(waits), owner: `2 ${TENANT}` }],
  ['the tenant is another one', { ...kept(waits), owner: '1 other' }],
])('nothing stays when %s', async (_, found) => {
  const { stored } = await device(found)
  const sent = start('/diary', { [DAY]: () => json(now) })

  expect(await screen.findByText('Milk')).toBeVisible()
  await vi.waitFor(() => {
    expect(stored()).toBeUndefined()
  })
  expect(sent()).toEqual([])
})

test('nothing stays when the consent was taken back somewhere else', async () => {
  const { stored } = await device(kept())
  start('/diary', { [DAY]: () => json({ ...now, canLog: false }) })

  await vi.waitFor(() => {
    expect(stored()).toBeUndefined()
  })
})

test('nothing stays when the consent is taken back here', async () => {
  const { stored, told } = await device(kept())
  start('/consents', {
    [DAY]: () => json(now),
    'PUT /identity/v1/me/consents/HEALTH_DATA': noContent,
  })

  await userEvent.click(await screen.findByRole('checkbox', { name: /Health data/ }))
  await vi.waitFor(() => {
    expect(stored()).toBeUndefined()
  })
  expect(told()).toContain('forget')
})

test('a change that arrived stays in its day when the connection goes right after', async () => {
  const removal: Change = {
    ...{ key: 'the-second-key', date: today(), tried: false },
    ...{ kind: 'remove', id: uuid(10), entry: entry() },
  }
  const { stored } = await device(kept(waits, removal))
  start('/notifications', {
    [DAY]: lost,
    [ENTRIES]: () => json({ id: uuid(20) }, 201),
    [`DELETE /nutrition/v1/entries/${uuid(10)}`]: lost,
  })

  await vi.waitFor(() => {
    expect(stored()?.changes).toMatchObject([{ key: 'the-second-key', tried: true }])
  })
  const entries = stored()?.days[today()]?.entries
  expect(entries?.map(({ id }) => id)).toEqual([uuid(10), uuid(20)])
  expect(entries?.some((it) => 'waiting' in it)).toBe(false)
})

test('another tenant is only opened once everything was sent', async () => {
  const other = '0193e0a0-0000-7000-8000-000000000002'
  const { stored } = await device(kept(waits))
  const sent = start('/notifications', {
    [DAY]: () => json(now),
    [ENTRIES]: () => problem(503, 'platform.unavailable'),
    'GET /tenant/v1/me/tenants': () =>
      json({
        items: [
          { id: TENANT, name: 'Box', role: 'MEMBER' },
          { id: other, name: 'Pool', role: 'MEMBER' },
        ],
      }),
    'PUT /tenant/v1/me/active-tenant': noContent,
  })

  await userEvent.click(await screen.findByRole('button', { name: /Box/ }))
  await userEvent.click(await screen.findByRole('menuitemradio', { name: /Pool/ }))
  expect(await screen.findByText(/1 change waits to be sent/)).toBeVisible()
  expect(stored()?.changes).toHaveLength(1)
  expect(sent().some(({ to }) => to.endsWith('active-tenant'))).toBe(false)
})

test('what waits stays while no tenant is chosen', async () => {
  const { stored } = await device(kept(waits))
  stubRoutes({
    'PUT /identity/v1/me': () => json(me()),
    'GET /tenant/v1/me/tenants': () => json({ items: [] }),
  })
  const manager = open('/')
  resumed(manager, () => ({}))
  render(<App userManager={manager} />)

  expect(await screen.findByRole('heading', { level: 1 })).toBeVisible()
  expect(stored()?.changes).toHaveLength(1)
})

test('signing out waits for what was not sent, and leaves nothing', async () => {
  const { stored } = await device(kept(waits))
  let isAway = true
  const sent = start('/notifications', {
    [DAY]: () => json(now),
    [ENTRIES]: () => (isAway ? problem(503, 'platform.unavailable') : json({ id: 'x' }, 201)),
  })
  const signOut = async () => {
    await userEvent.click(await screen.findByRole('button', { name: /^Account of/ }))
    await userEvent.click(await screen.findByRole('menuitem', { name: 'Sign out' }))
  }

  await signOut()
  expect(await screen.findByText(/1 change waits to be sent/)).toBeVisible()
  expect(stored()?.changes).toHaveLength(1)
  isAway = false
  await signOut()
  await vi.waitFor(() => {
    expect(stored()).toBeUndefined()
  })
  expect(
    sent()
      .filter(({ to }) => to === ENTRIES)
      .at(-1)?.key,
  ).toBe('the-first-key')
})
