import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { json, noContent, problem } from '@/test/fakes'
import { milk, start, uuid } from '@/test/nutrition'

const shake = (change = {}) => ({
  id: uuid(30),
  name: 'Shake',
  portions: 2,
  shared: false,
  mine: true,
  perPortion: { energyKcal: 60 },
  ...change,
})
const food = (amount: number) => ({
  foodId: milk.id,
  name: 'Milk',
  brand: 'Casa',
  amount,
  measure: 'ML',
  nutrients: {},
})
const ONE = `/nutrition/v1/recipes/${uuid(30)}`
const click = async (name: string) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}

test('a recipe is written down from foods', async () => {
  const sent = start('/recipes', {
    'GET /nutrition/v1/recipes': () => json({ items: [], nextCursor: null }),
    'POST /nutrition/v1/recipes': () => json({ id: uuid(30) }, 201),
    'GET /food-catalog/v1/foods': () => json({ items: [milk] }),
    [`GET ${ONE}`]: () => json({ recipe: shake(), ingredients: [food(200)] }),
  })

  expect(await screen.findByText('No recipes yet.')).toBeVisible()
  await userEvent.click(screen.getByRole('link', { name: 'New recipe' }))
  await click('Save recipe')
  expect(await screen.findByText('Add at least one ingredient.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('Name'), 'Shake')
  await userEvent.clear(screen.getByLabelText('Portions'))
  await userEvent.type(screen.getByLabelText('Portions'), '2')
  for (const amount of ['2', '3']) {
    await click('Add ingredient')
    await userEvent.type(await screen.findByLabelText('Search by name or barcode'), 'milk')
    await userEvent.click(await screen.findByRole('button', { name: /^Milk/ }))
    await userEvent.clear(await screen.findByLabelText('Amount'))
    await userEvent.type(screen.getByLabelText('Amount'), amount)
    await click('Add ingredient')
  }
  expect(await screen.findByText('750 ml')).toBeVisible()
  const [, second] = screen.getAllByRole('button', { name: 'Remove Milk' })
  await userEvent.click(second ?? document.body)
  expect(screen.queryByText('750 ml')).toBeNull()
  await click('Save recipe')

  expect(await screen.findByRole('heading', { name: 'Shake' })).toBeVisible()
  expect(sent()[0]?.body).toEqual({
    name: 'Shake',
    portions: 2,
    ingredients: [{ id: milk.id, servings: { label: 'cup', count: 2 } }],
    shared: false,
  })
})

test('a recipe is cooked for more people and removed', async () => {
  let portions = 2
  const sent = start(`/recipes/${uuid(30)}`, {
    [`GET ${ONE}`]: () =>
      json({ recipe: shake({ portions }), ingredients: [food(100 * portions)] }),
    [`DELETE ${ONE}`]: noContent,
    'GET /nutrition/v1/recipes': () => json({ items: [shake()], nextCursor: null }),
  })

  expect(await screen.findByText('200 ml')).toBeVisible()
  portions = 6
  await userEvent.clear(screen.getByLabelText('Portions to cook'))
  expect(await screen.findByText('Enter a number that makes sense.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('Portions to cook'), '6')
  expect(await screen.findByText('600 ml')).toBeVisible()

  await click('Remove recipe')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }),
  )
  expect(await screen.findByRole('heading', { name: 'Recipes' })).toBeVisible()
  expect(sent()[0]?.to).toBe(`DELETE ${ONE}`)
})

test('a shared recipe is removed by staff only', async () => {
  start(`/recipes/${uuid(30)}`, {
    [`GET ${ONE}`]: () => json({ recipe: shake({ shared: true }), ingredients: [food(1)] }),
  })
  expect(await screen.findByText('Shared')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Remove recipe' })).toBeNull()
})

test('a recipe that is gone says so', async () => {
  start(`/recipes/${uuid(30)}`, {})
  expect(await screen.findByRole('alert')).toHaveTextContent('does not exist any more')
})

test('when the amounts for more people do not arrive, the recipe stays', async () => {
  let calls = 0
  start(`/recipes/${uuid(30)}`, {
    [`GET ${ONE}`]: () =>
      ++calls > 1
        ? problem(422, 'platform.invalid')
        : json({ recipe: shake(), ingredients: [food(200)] }),
  })
  await userEvent.type(await screen.findByLabelText('Portions to cook'), '0')

  expect(await screen.findByRole('alert')).toBeVisible()
  expect(screen.getByRole('heading', { name: 'Shake' })).toBeVisible()
  expect(screen.getByLabelText('Portions to cook')).toHaveValue('20')
  // The amounts for 2 portions would be wrong for 20.
  expect(screen.queryByText('200 ml')).toBeNull()
})

test('a recipe removed by an attempt whose answer was lost leaves the list', async () => {
  const kept = [shake()]
  start('/recipes', {
    'GET /nutrition/v1/recipes': () => json({ items: kept, nextCursor: null }),
    [`GET ${ONE}`]: () => json({ recipe: shake(), ingredients: [food(200)] }),
    [`DELETE ${ONE}`]: () => {
      kept.pop()
      return problem(404, 'platform.not-found')
    },
  })
  await userEvent.click(await screen.findByRole('link', { name: 'Shake' }))
  await click('Remove recipe')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Remove' }),
  )
  expect(await screen.findByText('No recipes yet.')).toBeVisible()
})
