import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { item, json, renderWithApi, stubApi } from '@/test/fakes'
import { ItemsPage } from './items'

const page = (items: ReturnType<typeof item>[], next: string | null = null) => json({ items, next })
const nameField = () => screen.getByLabelText('Name')
const register = () => screen.getByRole('button', { name: 'Register' })

test('lists the items and loads the next page on demand', async () => {
  const api = stubApi((request) =>
    new URL(request.url).searchParams.has('cursor')
      ? page([item('Second page')])
      : page([item('Yoga mat')], '0194d3f0-0000-7000-8000-000000000001'),
  )
  renderWithApi(<ItemsPage />)

  expect(await screen.findByText('Yoga mat')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: 'Show more' }))

  expect(await screen.findByText('Second page')).toBeVisible()
  expect(screen.getByText('Yoga mat')).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Show more' })).toBeNull()
  expect(api.mock.calls[1]?.[0].url).toContain('cursor=0194d3f0-0000-7000-8000-000000000001')
})

test('a next page that cannot be loaded says so and can be tried again', async () => {
  let broken = true
  stubApi((request) => {
    if (!new URL(request.url).searchParams.has('cursor')) return page([item('Yoga mat')], 'c')
    return broken ? json({}, 503) : page([item('Second page')])
  })
  renderWithApi(<ItemsPage />)

  await userEvent.click(await screen.findByRole('button', { name: 'Show more' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('next items could not be loaded')
  expect(screen.getByText('Yoga mat')).toBeVisible()
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Show more' }))
  expect(await screen.findByText('Second page')).toBeVisible()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('a registered item shows up although the list follows with a delay', async () => {
  const created = item('Foam roller')
  let looks = 0
  let sent: unknown
  stubApi(async (request) => {
    if (request.method === 'POST') {
      sent = await request.json()
      return json({ id: created.id }, 201)
    }
    looks++
    return page(looks > 3 ? [created] : [])
  })
  renderWithApi(<ItemsPage />)
  expect(await screen.findByText(/No items yet/)).toBeVisible()

  await userEvent.type(nameField(), '  Foam roller ')
  await userEvent.click(register())

  expect(await screen.findByText('“Foam roller” is registered.')).toBeVisible()
  expect(sent).toEqual({ name: 'Foam roller' })
  expect(await screen.findByRole('cell', { name: 'Foam roller' }, { timeout: 4000 })).toBeVisible()
  expect(nameField()).toHaveValue('')
  expect(nameField()).toHaveFocus()
})

test('sending again after a lost answer repeats the key, a new item gets a new one', async () => {
  const keys: (string | null)[] = []
  let online = false
  stubApi((request) => {
    if (request.method === 'GET') return page([])
    keys.push(request.headers.get('Idempotency-Key'))
    if (!online) throw new TypeError('network')
    return json({ id: crypto.randomUUID() }, 201)
  })
  renderWithApi(<ItemsPage />)

  await userEvent.type(nameField(), 'Band')
  await userEvent.click(register())
  expect(await screen.findByText(/No connection/, undefined, { timeout: 6000 })).toBeVisible()
  expect(nameField()).toHaveValue('Band')
  online = true
  await userEvent.click(register())
  await screen.findByText('“Band” is registered.')
  await userEvent.type(nameField(), 'Band')
  await userEvent.click(register())
  await waitFor(() => {
    expect(keys).toHaveLength(5)
  })

  expect(new Set(keys.slice(0, 4)).size).toBe(1)
  expect(keys[4]).not.toBe(keys[0])
}, 15_000)

test('an empty or too long name is refused before it is sent', async () => {
  const api = stubApi(() => page([]))
  renderWithApi(<ItemsPage />)

  await userEvent.type(nameField(), '   ')
  await userEvent.click(register())
  expect(await screen.findByText('Enter a name.')).toBeVisible()
  expect(nameField()).toBeInvalid()

  await userEvent.clear(nameField())
  await userEvent.paste('x'.repeat(121))
  await userEvent.click(register())
  expect(await screen.findByText('Use at most 120 characters.')).toBeVisible()
  expect(api.mock.calls.every(([request]) => request.method === 'GET')).toBe(true)
})

test('a name of exactly 120 characters is sent', async () => {
  const api = stubApi((request) =>
    request.method === 'GET' ? page([]) : json({ id: crypto.randomUUID() }, 201),
  )
  renderWithApi(<ItemsPage />)
  await userEvent.click(nameField())
  await userEvent.paste('x'.repeat(120))
  await userEvent.click(register())
  expect(await screen.findByText(/is registered/)).toBeVisible()
  expect(api.mock.calls.some(([request]) => request.method === 'POST')).toBe(true)
})

test.each([
  ['platform.validation-failed', 422, /this one is not accepted/],
  ['platform.internal', 500, /wrong on our side/],
])('a refusal with %s is explained', async (code, status, message) => {
  stubApi((request) =>
    request.method === 'GET'
      ? page([])
      : json({ type: 'about:blank', title: 'x', status, code }, status, 'application/problem+json'),
  )
  renderWithApi(<ItemsPage />)
  await userEvent.type(nameField(), 'Mat')
  await userEvent.click(register())
  expect(await screen.findByText(message)).toBeVisible()
})

test('a list that cannot be loaded can be tried again', async () => {
  let broken = true
  stubApi(() => (broken ? json({}, 503) : page([item('Yoga mat')])))
  renderWithApi(<ItemsPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('could not be loaded')
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('Yoga mat')).toBeVisible()
})
