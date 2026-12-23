import { Blob as NodeBlob } from 'node:buffer'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, expect, test, vi } from 'vitest'
import type { Analysis } from '@/api/client'
import { smallPhoto } from '@/lib/photo'
import { json, noContent, problem } from '@/test/fakes'
import { DATE, milk, start, uuid } from '@/test/nutrition'

vi.mock('@/lib/photo', () => ({ smallPhoto: vi.fn() }))

const ID = uuid(40)
const NEXT = uuid(41)
const ANALYSIS = `GET /photo-analysis/v1/analyses/${ID}`
const PHOTOS = 'POST /photo-analysis/v1/photos'
const SENTENCES = 'POST /photo-analysis/v1/sentences'
const ENTRIES = `POST /nutrition/v1/diary/${DATE}/entries`
const VERDICT = `PUT /photo-analysis/v1/analyses/${ID}/verdict`

const read = (change: Partial<Analysis> = {}): Analysis => ({
  id: ID,
  kind: 'PHOTO',
  state: 'READ',
  why: null,
  candidates: [
    { name: 'Milk', grams: 200, confidence: 90 },
    { name: 'Moon cheese', grams: 40, confidence: 20 },
  ],
  ...change,
})
const button = (name: string | RegExp) => screen.findByRole('button', { name })
const click = async (name: string | RegExp) => {
  await userEvent.click(await button(name))
}
const field = (name: string | RegExp) => screen.findByRole('textbox', { name })

async function open(routes: Parameters<typeof start>[1]) {
  const sent = start(`/diary/${DATE}/add?meal=LUNCH`, {
    'GET /photo-analysis/v1/allowance': () => json({ leftToday: 12, leftThisMonth: 1 }),
    [PHOTOS]: () => json({ id: ID }, 202),
    [ANALYSIS]: () => json(read()),
    [ENTRIES]: () => json({ id: uuid(20) }, 201),
    [VERDICT]: noContent,
    'GET /food-catalog/v1/foods': () => json({ items: [milk] }),
    ...routes,
  })
  await click('Photo or words')
  return sent
}
const upload = async () => {
  const file = new File(['x'], 'lunch.jpg', { type: 'image/jpeg' })
  await userEvent.upload(await screen.findByLabelText('Choose a photo'), file)
}

beforeEach(() => {
  // The fakes read every body as JSON, and the fetch of Node knows only its own blobs.
  const photo = new NodeBlob(['"jpeg"'], { type: 'image/jpeg' }) as Blob
  vi.mocked(smallPhoto).mockResolvedValue(photo)
})

test('a photo becomes foods that are checked before they are logged', async () => {
  let looks = 0
  const sent = await open({
    [ANALYSIS]: () => json(++looks > 1 ? read() : read({ state: 'WAITING', candidates: [] })),
  })
  expect(await screen.findByText('1 question left today.')).toBeVisible()
  await upload()
  expect(await screen.findByText(/Looking at it/)).toBeVisible()

  expect(await screen.findByText('Is this right?', {}, { timeout: 4000 })).toBeVisible()
  expect(await screen.findAllByText(/120 kcal/)).toHaveLength(1)
  expect(screen.getByText(/unsure/)).toBeVisible()
  expect(sent().map(({ to }) => to)).toEqual([PHOTOS])

  await click('Leave out Moon cheese')
  const weight = await field('Weight of Milk (g)')
  await userEvent.clear(weight)
  await click('Add 1 food to diary')
  expect(await screen.findByText('Enter a number that makes sense.')).toBeVisible()
  await userEvent.type(weight, '150')
  await click('Add 1 food to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  const [, entry, verdict] = sent()
  expect(entry?.body).toEqual({ meal: 'LUNCH', food: { id: milk.id, amount: 150 } })
  expect(verdict?.body).toEqual({
    eaten: [{ candidate: 0, name: 'Milk', grams: 150, foodId: milk.id }],
  })
})

test('a food the catalog does not know is chosen by hand', async () => {
  let known = false
  const sent = await open({
    'GET /food-catalog/v1/foods': () => json({ items: known ? [{ ...milk, name: 'Gouda' }] : [] }),
    [ANALYSIS]: () => json(read({ candidates: read().candidates.slice(1) })),
  })
  await upload()
  expect(await screen.findByText(/Not in the food catalog/)).toBeVisible()
  await click('Add 1 food to diary')
  expect(sent()).toHaveLength(1)

  await click('Choose another food for Moon cheese')
  await click('Cancel')
  await click('Choose another food for Moon cheese')
  known = true
  await userEvent.type(await screen.findByLabelText('Search by name or barcode'), 'gouda')
  await click(/^Gouda/)
  await click('Add 1 food to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  expect(sent().at(-1)?.body).toEqual({
    eaten: [{ candidate: 0, name: 'Gouda', grams: 40, foodId: milk.id }],
  })
})

test('a sentence is asked about and corrected with another one', async () => {
  const sent = await open({
    [SENTENCES]: (body) => json({ id: (body as { after?: string }).after ? NEXT : ID }, 202),
    [`GET /photo-analysis/v1/analyses/${NEXT}`]: () =>
      json(read({ id: NEXT, candidates: [{ name: 'Tea', grams: 250, confidence: 80 }] })),
  })
  expect(await button('Ask')).toBeDisabled()
  await userEvent.type(await field('What did you eat?'), 'a glass of milk')
  await click('Ask')
  await userEvent.type(await field('Something wrong? Say it'), 'it was tea')
  await click('Correct')

  expect(await field('Weight of Tea (g)')).toHaveValue('250')
  expect(screen.queryByLabelText('Weight of Milk (g)')).toBeNull()
  expect(sent().map(({ body }) => body)).toEqual([
    { text: 'a glass of milk' },
    { text: 'it was tea', after: ID },
  ])
  await click('Start again')
  expect(await field('What did you eat?')).toHaveValue('')
})

test('what was logged before something failed is not logged twice', async () => {
  let broken = true
  let calls = 0
  const sent = await open({
    [ENTRIES]: () =>
      ++calls > 1 && broken ? problem(503, 'platform.unavailable') : json({ id: uuid(20) }, 201),
    [VERDICT]: () => problem(503, 'platform.unavailable'),
  })
  await upload()
  await click('Add 2 foods to diary')
  expect(await screen.findByRole('alert')).toHaveTextContent('does not work at the moment')
  expect(await screen.findByText('In your diary')).toBeVisible()
  expect(await field('Weight of Milk (g)')).toBeDisabled()
  broken = false
  await click('Add 2 foods to diary')

  expect(await screen.findByRole('heading', { name: 'Diary' })).toBeVisible()
  const keys = sent().flatMap(({ to, key }) => (to === ENTRIES ? [key] : []))
  // The first is not sent again, the second with the same key.
  expect(keys).toHaveLength(3)
  expect(keys[2]).toBe(keys[1])
  expect(sent().at(-1)?.body).toMatchObject({ eaten: [{ candidate: 0 }, { candidate: 1 }] })
})

test('what may be in the diary stays as it was sent, what was refused can be changed', async () => {
  let status = 503
  await open({ [ENTRIES]: () => problem(status, 'platform.unavailable') })
  await upload()
  await click('Add 2 foods to diary')
  await screen.findByRole('alert')
  expect(await field('Weight of Milk (g)')).toBeDisabled()
  expect(await field('Weight of Moon cheese (g)')).toBeEnabled()
  expect(screen.getByLabelText('Meal')).toBeDisabled()

  status = 422
  await click('Add 2 foods to diary')
  await waitFor(async () => {
    expect(await field('Weight of Milk (g)')).toBeEnabled()
  })
})

test('nothing is logged before every food was looked up', async () => {
  let isReady = false
  await open({
    'GET /food-catalog/v1/foods': async () => {
      await waitFor(() => {
        expect(isReady).toBe(true)
      })
      return json({ items: [milk] })
    },
  })
  await upload()
  expect(await button('Add 2 foods to diary')).toBeDisabled()
  isReady = true
  await waitFor(async () => {
    expect(await button('Add 2 foods to diary')).toBeEnabled()
  })
})

test('when every guess was wrong, that is told', async () => {
  const sent = await open({})
  await upload()
  await click('Leave out Milk')
  await click('Leave out Moon cheese')
  expect(await button(/^Add 0/)).toBeDisabled()
  await click('Start again')

  await waitFor(() => {
    expect(sent().at(-1)).toMatchObject({ to: VERDICT, body: { eaten: [] } })
  })
})

test.each([
  [read({ state: 'FAILED', why: 'NO_ANSWER', candidates: [] }), /could not be read/],
  [read({ state: 'FAILED', why: 'BUDGET', candidates: [] }), /not available at the moment/],
  [read({ candidates: [] }), 'No food was recognised.'],
])('when there is no answer the page says why, and one can ask again', async (analysis, text) => {
  await open({ [ANALYSIS]: () => json(analysis) })
  await upload()

  expect(await screen.findByText(text)).toBeVisible()
  expect(await screen.findByLabelText('Choose a photo')).toBeEnabled()
})

test('a question can be stopped, and refusals are explained', async () => {
  const sent = await open({
    [ANALYSIS]: () => json(read({ state: 'WAITING', candidates: [] })),
    [`DELETE /photo-analysis/v1/analyses/${ID}`]: noContent,
    [SENTENCES]: () => problem(429, 'photo-analysis.spent-today'),
  })
  await upload()
  await click('Stop')
  await waitFor(() => {
    expect(sent().at(-1)?.to).toBe(`DELETE /photo-analysis/v1/analyses/${ID}`)
  })
  await userEvent.type(await field('What did you eat?'), 'milk')
  await click('Ask')
  expect(await screen.findByText(/asked as often as you can today/)).toBeVisible()
  vi.mocked(smallPhoto).mockRejectedValue(new Error('no photo'))
  await upload()
  expect(await screen.findByText(/cannot be read as a photo/)).toBeVisible()
})

test('an answer that cannot be loaded is asked for again', async () => {
  let broken = true
  await open({ [ANALYSIS]: () => (broken ? problem(404, 'platform.not-found') : json(read())) })
  await upload()
  expect(await screen.findByText('This does not exist any more.')).toBeVisible()
  broken = false
  await click('Try again')
  expect(await screen.findByText('Is this right?')).toBeVisible()
})
