import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import type { ApiKey, Webhook, WebhookDelivery } from '@/api/client'
import { start, uuid } from '@/test/booking'
import { json, noContent, problem } from '@/test/fakes'

const API = '/integration/v1'
const ADMIN = ['integrations:manage']
const URL = 'https://example.com/vivara'
const key: ApiKey = {
  id: uuid(1),
  name: 'Website',
  permissions: ['members:read', 'classes:manage'],
  createdAt: '2026-12-01T10:30:00Z',
}
const webhook = (change: Partial<Webhook> = {}): Webhook => ({
  id: uuid(2),
  url: URL,
  events: ['booking.changed'],
  createdAt: '2026-12-01T10:30:00Z',
  failingSince: null,
  on: true,
  ...change,
})
const delivery: WebhookDelivery = {
  id: uuid(3),
  eventId: uuid(4),
  event: 'booking.changed',
  state: 'FAILED',
  attempts: 7,
  outcome: 'HTTP 500',
  createdAt: '2026-12-01T10:30:00Z',
  nextAt: null,
}
const items = (...all: unknown[]) => json({ items: all })
const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const page = (routes: Parameters<typeof start>[1] = {}, perms = ADMIN) =>
  start(
    '/integrations',
    { [`GET ${API}/api-keys`]: () => items(), [`GET ${API}/webhooks`]: () => items(), ...routes },
    perms,
  )

test('a new key shows its secret once and can be copied', async () => {
  const { sent } = page({
    [`POST ${API}/api-keys`]: () =>
      json({ id: uuid(1), clientId: 'key-1', clientSecret: 's3cret' }, 201),
  })

  expect(await screen.findByText('There are no keys.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('What is it for?'), ' Website ')
  await userEvent.click(screen.getByLabelText('Read who is in the centre'))
  await userEvent.click(screen.getByLabelText('See and give credits'))
  await userEvent.click(screen.getByLabelText('See and give credits'))
  await click('Create the key')

  const secret = within(await screen.findByRole('region', { name: 'Your new key' }))
  expect(secret.getByText('key-1')).toBeVisible()
  expect(secret.getByText('s3cret')).toBeVisible()
  await userEvent.setup().click(secret.getByRole('button', { name: 'Copy client_secret' }))
  expect(await secret.findByText('client_secret is copied.')).toBeVisible()
  expect(await navigator.clipboard.readText()).toBe('s3cret')
  expect(screen.getByLabelText('What is it for?')).toHaveValue('')
  expect(screen.getByLabelText('Read who is in the centre')).not.toBeChecked()
  expect(sent()).toMatchObject([
    {
      to: `POST ${API}/api-keys`,
      body: { name: 'Website', permissions: ['members:read'] },
      key: expect.any(String) as string,
    },
  ])
})

test('a key needs a name and something that it may do', async () => {
  const { sent } = page()

  await click('Create the key')

  expect(await screen.findByLabelText('What is it for?')).toHaveAccessibleDescription(
    'Give it a name, so that you know it later.',
  )
  expect(screen.getByRole('group', { name: 'What it may do' })).toHaveAccessibleDescription(
    'Choose at least one.',
  )
  expect(sent()).toEqual([])
})

test('a key is removed after a question', async () => {
  const { sent } = page({
    [`GET ${API}/api-keys`]: () => items(key),
    [`DELETE ${API}/api-keys/${uuid(1)}`]: noContent,
  })

  expect(
    await screen.findByText('Read who is in the centre · Plan classes, places and closed days'),
  ).toBeVisible()
  await click('Remove the key Website')
  const question = within(await screen.findByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name: 'Remove' }))

  await vi.waitFor(() => {
    expect(sent()).toMatchObject([{ to: `DELETE ${API}/api-keys/${uuid(1)}` }])
  })
})

test('a new webhook shows its secret once', async () => {
  const { sent } = page({
    [`POST ${API}/webhooks`]: () => json({ id: uuid(2), secret: 'whsec_abc' }, 201),
  })

  await userEvent.type(await screen.findByLabelText('Address'), 'example.com')
  await click('Add the webhook')
  expect(screen.getByLabelText('Address')).toHaveAccessibleDescription(
    'Write an address that begins with https://.',
  )
  expect(screen.getByText('Choose at least one.')).toBeVisible()
  expect(sent()).toEqual([])
  await userEvent.clear(screen.getByLabelText('Address'))
  await userEvent.type(screen.getByLabelText('Address'), URL)
  await userEvent.click(screen.getByLabelText('Bookings of classes'))
  await click('Add the webhook')

  expect(await screen.findByText('whsec_abc')).toBeVisible()
  expect(screen.getByLabelText('Address')).toHaveValue('')
  expect(sent()).toMatchObject([
    { to: `POST ${API}/webhooks`, body: { url: URL, events: ['booking.changed'] } },
  ])
})

test('what a centre has too many of is said in words', async () => {
  page({ [`POST ${API}/webhooks`]: () => problem(409, 'integration.too-many') })

  await userEvent.type(await screen.findByLabelText('Address'), URL)
  await userEvent.click(screen.getByLabelText('Appointments'))
  await click('Add the webhook')

  expect(
    await screen.findByText('There are as many of these as there can be. Remove one first.'),
  ).toBeVisible()
  expect(screen.getByLabelText('Address')).toHaveValue(URL)
})

test('what was sent to a webhook can be seen and sent again', async () => {
  const { sent } = page({
    [`GET ${API}/webhooks`]: () => items(webhook({ failingSince: '2026-12-01T10:30:00Z' })),
    [`GET ${API}/webhooks/${uuid(2)}/deliveries`]: () => items(delivery),
    [`POST ${API}/deliveries/${uuid(3)}/redelivery`]: noContent,
  })

  expect(await screen.findByText('The last message did not arrive. We try again.')).toBeVisible()
  await click(`Sent messages to ${URL}`)
  expect(await screen.findByText('Bookings of classes · 7 attempts · HTTP 500')).toBeVisible()
  expect(screen.getByText('Given up')).toBeVisible()
  await click(/^Send again what was sent on /)

  await vi.waitFor(() => {
    expect(sent()).toMatchObject([{ to: `POST ${API}/deliveries/${uuid(3)}/redelivery` }])
  })
})

test('a webhook that was switched off is switched on again, or removed', async () => {
  const { sent } = page({
    [`GET ${API}/webhooks`]: () => items(webhook({ on: false })),
    [`GET ${API}/webhooks/${uuid(2)}/deliveries`]: () => items(),
    [`POST ${API}/webhooks/${uuid(2)}/activation`]: noContent,
    [`DELETE ${API}/webhooks/${uuid(2)}`]: noContent,
  })

  await click(`Switch on ${URL}`)
  await click(`Sent messages to ${URL}`)
  expect(await screen.findByText('Nothing was sent in the last seven days.')).toBeVisible()
  await click(`Remove ${URL}`)
  const question = within(await screen.findByRole('alertdialog'))
  await userEvent.click(question.getByRole('button', { name: 'Remove' }))

  await vi.waitFor(() => {
    expect(sent().map(({ to }) => to)).toEqual([
      `POST ${API}/webhooks/${uuid(2)}/activation`,
      `DELETE ${API}/webhooks/${uuid(2)}`,
    ])
  })
})

test('lists that do not load can be asked for again', async () => {
  let isBroken = true
  page({
    [`GET ${API}/api-keys`]: () => (isBroken ? problem(403, 'platform.forbidden') : items(key)),
  })

  const again = await screen.findByRole('button', { name: 'Try again' })
  isBroken = false
  await userEvent.click(again)

  expect(await screen.findByText('Website')).toBeVisible()
})

test('only administrators see the page and the way to it', async () => {
  page({}, ['classes:manage'])

  expect(await screen.findByRole('heading', { name: 'Other tools' })).toBeVisible()
  expect(screen.queryByText('New key')).toBeNull()
  expect(screen.queryByRole('link', { name: 'Other tools' })).toBeNull()
})
