import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { json, noContent, problem } from '@/test/fakes'
import { DATE, day, entry, GOAL, milk, start, uuid } from '@/test/nutrition'

const DAY = `GET /nutrition/v1/diary/${DATE}`
const ENTRIES = `POST /nutrition/v1/diary/${DATE}/entries`
const field = (name: string | RegExp) => screen.findByRole('textbox', { name })
const button = (name: string | RegExp) => screen.findByRole('button', { name })
const click = async (name: string | RegExp) => {
  await userEvent.click(await button(name))
}
const retype = async (name: string | RegExp, text: string) => {
  await userEvent.clear(await field(name))
  await userEvent.type(await field(name), text)
}

test('a day shows its meals and what is left of the target', async () => {
  start(`/diary/${DATE}`, {
    [DAY]: () =>
      json(
        day({
          entries: [
            entry(),
            entry({
              id: uuid(11),
              kind: 'QUICK',
              name: null,
              brand: null,
              amount: null,
              measure: null,
              meal: 'DINNER',
            }),
          ],
          totals: { energyKcal: 2150, proteinG: 8, fiberG: 3 },
          incomplete: ['proteinG'],
          target: { from: '2026-11-01', goal: GOAL },
        }),
      ),
  })

  expect(await screen.findByText('Milk')).toBeVisible()
  expect(screen.getByText('Casa · 250 ml')).toBeVisible()
  expect(screen.getByText('Quick entry')).toBeVisible()
  expect(screen.getByText(/150 kcal over your target/)).toBeVisible()
  expect(screen.getByText('≥ 8 g of 100 g')).toBeVisible()
  expect(screen.getByText(/some foods do not say/)).toBeVisible()
  expect(screen.getByRole('link', { name: 'Add to Lunch' })).toHaveAttribute(
    'href',
    `/diary/${DATE}/add?meal=LUNCH`,
  )
})

test('after the consent the diary opens by itself', async () => {
  let looks = 0
  const sent = start(
    `/diary/${DATE}`,
    {
      [DAY]: () => {
        // The diary hears of the consent a moment later.
        const agreed = sent().length > 0 && ++looks > 1
        return json(day({ canLog: agreed }))
      },
    },
    { agreed: false },
  )

  expect(await screen.findByText(/Only you see your diary/)).toBeVisible()
  expect(screen.queryByRole('link', { name: /Add to/ })).toBeNull()
  await click('Agree and start')

  expect(await screen.findByText(/your diary is being opened/)).toBeVisible()
  expect(await screen.findByRole('link', { name: 'Add to Lunch' }, { timeout: 4000 })).toBeVisible()
  expect(sent()[0]?.body).toEqual({ version: 1, granted: true })
})

test('an entry is changed and removed', async () => {
  const entries = [entry()]
  const sent = start(`/diary/${DATE}`, {
    [DAY]: () => json(day({ entries })),
    [`PUT /nutrition/v1/entries/${uuid(10)}`]: noContent,
    [`DELETE /nutrition/v1/entries/${uuid(10)}`]: () => {
      entries.pop()
      return noContent()
    },
  })

  await click('Change Milk')
  await retype('Amount (ml)', '0')
  await click('Save')
  expect(await screen.findByText('Enter a number that makes sense.')).toBeVisible()
  await retype('Amount (ml)', '12,5')
  await userEvent.selectOptions(screen.getByLabelText('Meal'), 'Lunch')
  await click('Save')
  await waitFor(() => {
    expect(screen.queryByLabelText('Meal')).toBeNull()
  })
  expect(sent()[0]?.body).toEqual({ meal: 'LUNCH', amount: 12.5 })

  await click('Remove Milk')
  await waitFor(() => {
    expect(screen.queryByText('Milk')).toBeNull()
  })
})

test('a meal is repeated from the day before', async () => {
  const sent = start(`/diary/${DATE}`, {
    [`POST /nutrition/v1/diary/${DATE}/copies`]: () => json({ entries: 0 }, 201),
  })

  await click('Repeat from the day before: Lunch')

  expect(await screen.findByText('There was nothing the day before.')).toBeVisible()
  expect(sent()[0]?.body).toEqual({ from: '2026-11-30', meal: 'LUNCH' })
  expect(sent()[0]?.key).toBeTruthy()
})

test('a day that is none is today, and one that cannot be loaded can be tried again', async () => {
  let broken = true
  const today = new Date().toLocaleDateString('sv')
  start('/diary/2026-02-30', {
    [`GET /nutrition/v1/diary/${today}`]: () =>
      broken ? problem(503, 'platform.unavailable') : json(day({ date: today })),
  })

  expect(await screen.findByRole('alert')).toHaveTextContent('does not work at the moment')
  broken = false
  await click('Try again')
  expect(await screen.findByText('Eaten today')).toBeVisible()
})

test('a food is found by name and logged in servings', async () => {
  const sent = start(`/diary/${DATE}/add?meal=LUNCH`, {
    'GET /food-catalog/v1/foods': () => json({ items: [milk] }),
    [ENTRIES]: () => json({ id: uuid(20) }, 201),
  })

  await userEvent.type(await screen.findByLabelText('Search by name or barcode'), 'mil')
  expect(await screen.findByText('Casa · Open Food Facts')).toBeVisible()
  expect(screen.getByRole('link', { name: 'Open Database License' })).toBeVisible()
  await click(/^Milk/)
  expect(await screen.findByRole('heading', { name: 'Milk' })).toHaveFocus()
  await retype('Amount', '1,5')
  expect(within(screen.getByLabelText('This has')).getByText('225 kcal')).toBeVisible()
  await click('Add to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  expect(window.location.pathname).toBe(`/diary/${DATE}`)
  expect(sent()[0]?.body).toEqual({
    meal: 'LUNCH',
    food: { id: milk.id, servings: { label: 'cup', count: 1.5 } },
  })
})

test('an unknown barcode becomes a food of one’s own', async () => {
  const sent = start(
    `/diary/${DATE}/add?meal=LUNCH`,
    {
      'POST /food-catalog/v1/foods': () => json({ id: milk.id }, 201),
      [`GET /food-catalog/v1/foods/${milk.id}`]: () => json(milk),
      [ENTRIES]: () => problem(409, 'nutrition.day-full'),
    },
    { perms: ['foods:manage'] },
  )

  await userEvent.type(await screen.findByLabelText('Search by name or barcode'), '8410000000016')
  expect(await screen.findByText('No food has this barcode yet.')).toBeVisible()
  await click('Add it as a food of your own')
  expect(await field('Barcode (optional)')).toHaveValue('8410000000016')
  await click('Save')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await userEvent.type(await field('Name'), 'Milk')
  await userEvent.type(await field('Energy (kcal)'), '951')
  await userEvent.type(await field('Serving, such as “slice” (optional)'), 'cup')
  await click('Save')
  expect(await screen.findAllByText('Enter a number that makes sense.')).toHaveLength(2)
  await retype('Energy (kcal)', '60')
  await retype('Protein (g)', '3,2')
  await userEvent.type(await field('One serving has (g)'), '250')
  await userEvent.click(screen.getByLabelText('For everybody in my centre'))
  await click('Save')

  await userEvent.selectOptions(await screen.findByLabelText('Unit'), 'ml')
  await retype('Amount', '100')
  await click('Add to diary')
  expect(await screen.findByText(/This day has too many entries/)).toBeVisible()
  expect(sent().map(({ body }) => body)).toEqual([
    {
      name: 'Milk',
      barcode: '8410000000016',
      basis: 'G',
      nutrition: { energyKcal: 60, proteinG: 3.2 },
      servings: [{ label: 'cup', amount: 250 }],
      shared: true,
    },
    { meal: 'LUNCH', food: { id: milk.id, amount: 100 } },
  ])
})

test('portions of a recipe and calories by hand are logged', async () => {
  const toast = {
    id: uuid(30),
    name: 'Toast',
    portions: 2,
    shared: false,
    mine: true,
    perPortion: { energyKcal: 150 },
  }
  const sent = start(`/diary/${DATE}/add?meal=SNACK`, {
    'GET /nutrition/v1/recipes': () => json({ items: [toast], nextCursor: null }),
    [ENTRIES]: () => json({ id: uuid(20) }, 201),
  })

  await click('Recipe')
  await click('Add Toast')
  await retype('Portions', '2')
  expect(await screen.findByText('300 kcal')).toBeVisible()
  await click('Add to diary')
  await userEvent.click(await screen.findByRole('link', { name: 'Add to Dinner' }))
  await click('By hand')
  await click('Add to diary')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await waitFor(() => {
    expect(screen.getByLabelText('Energy (kcal)')).toHaveFocus()
  })
  await userEvent.type(await field('Name'), 'Pizza')
  await userEvent.type(await field('Energy (kcal)'), '800')
  await userEvent.type(await field('Fat (g)'), '30')
  await click('Add to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  expect(sent().map(({ body }) => body)).toEqual([
    { meal: 'SNACK', recipe: { id: toast.id, portions: 2 } },
    { meal: 'DINNER', quick: { name: 'Pizza', energyKcal: 800, fatG: 30 } },
  ])
})

test('calories by hand are corrected', async () => {
  const quick = entry({
    kind: 'QUICK',
    name: 'Pizza',
    brand: null,
    foodId: null,
    amount: null,
    measure: null,
    nutrients: { energyKcal: 8000, fatG: 30 },
  })
  const sent = start(`/diary/${DATE}`, {
    [DAY]: () => json(day({ entries: [quick] })),
    [`PUT /nutrition/v1/entries/${uuid(10)}`]: noContent,
  })

  await click('Change Pizza')
  await retype('Energy (kcal)', '1,800')
  await click('Save')

  await waitFor(() => {
    expect(screen.queryByLabelText('Meal')).toBeNull()
  })
  expect(sent()[0]?.body).toEqual({
    meal: 'BREAKFAST',
    quick: { name: 'Pizza', energyKcal: 1800, fatG: 30 },
  })
})

test('a lost answer is asked for again with the same key, a new entry has its own', async () => {
  let failing = true
  const sent = start(`/diary/${DATE}/add?meal=LUNCH`, {
    [ENTRIES]: () => (failing ? problem(503, 'platform.unavailable') : json({ id: uuid(20) }, 201)),
  })
  await click('By hand')
  await userEvent.type(await field('Energy (kcal)'), '100')
  await click('Add to diary')
  expect(await screen.findByRole('alert')).toBeVisible()
  const first = sent()[0]?.key
  await retype('Energy (kcal)', '200')
  await click('Add to diary')
  await waitFor(() => {
    expect(sent().at(-1)?.body).toEqual({ meal: 'LUNCH', quick: { energyKcal: 200 } })
  })
  const second = sent().at(-1)?.key
  expect(second).not.toBe(first)
  expect(await button('Add to diary')).toBeEnabled()
  failing = false
  await click('Add to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  expect(sent().at(-1)?.key).toBe(second)
})

test('a year can be typed digit by digit', async () => {
  start(`/diary/${DATE}`, {})
  const date = await screen.findByLabelText('Day')
  fireEvent.change(date, { target: { value: '0002-12-01' } })
  expect(date).toHaveValue('0002-12-01')
  expect(window.location.pathname).toBe(`/diary/${DATE}`)
  fireEvent.change(date, { target: { value: '2025-12-01' } })
  expect(window.location.pathname).toBe('/diary/2025-12-01')
})

test('without the consent nothing can be added, even if the diary has not heard yet', async () => {
  start(`/diary/${DATE}/add?meal=LUNCH`, {}, { agreed: false })
  expect(await screen.findByRole('button', { name: 'Agree and start' })).toBeVisible()
  expect(screen.queryByLabelText('Search by name or barcode')).toBeNull()
})
