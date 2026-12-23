import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, test, vi } from 'vitest'
import { savePreference } from '@/lib/preferences'
import { json, noContent, problem } from '@/test/fakes'
import { PERSON, start, uuid } from '@/test/booking'

const PREFERENCES = 'GET /notification/v1/me/preferences'
const wanted = { email: true, push: true, quietHours: null, remindHoursBefore: 24 }
const SUBSCRIBE = 'PUT /notification/v1/me/push-subscriptions'
const click = async (name: string) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}

/** A browser that can show messages; tells whether it is subscribed. */
function browser(answer: NotificationPermission = 'granted', subscribed = false) {
  const subscription = {
    toJSON: () => ({ endpoint: 'https://push.example/1', keys: { p256dh: 'p', auth: 'a' } }),
    unsubscribe: vi.fn(() => {
      state.current = null
      return Promise.resolve(true)
    }),
  }
  const state: { current: typeof subscription | null; key?: string } = {
    current: subscribed ? subscription : null,
  }
  const registration = {
    pushManager: {
      getSubscription: () => Promise.resolve(state.current),
      subscribe: ({ applicationServerKey }: { applicationServerKey: string }) => {
        state.current = subscription
        state.key = applicationServerKey
        return Promise.resolve(subscription)
      },
    },
  }
  Object.defineProperty(navigator, 'serviceWorker', {
    configurable: true,
    value: {
      ready: Promise.resolve(registration),
      register: vi.fn().mockResolvedValue(registration),
      getRegistration: () => Promise.resolve(registration),
    },
  })
  vi.stubGlobal('PushManager', vi.fn())
  vi.stubGlobal('Notification', {
    permission: 'default',
    requestPermission: () => Promise.resolve(answer),
  })
  return state
}

afterEach(() => {
  savePreference('push-owner', '')
  Reflect.deleteProperty(navigator, 'serviceWorker')
})

test('messages are chosen, with quiet hours', async () => {
  const { sent, introduced } = start('/notifications', {
    [PREFERENCES]: () => json(wanted),
    'PUT /notification/v1/me/preferences': noContent,
  })
  await userEvent.click(await screen.findByLabelText('Emails'))
  await userEvent.selectOptions(screen.getByLabelText(/^Remind me/), '2 hours before')
  await userEvent.click(screen.getByLabelText('No reminders at night'))
  await userEvent.clear(screen.getByLabelText('Until'))
  await userEvent.type(screen.getByLabelText('Until'), '22:00')
  await click('Save')
  expect(await screen.findByText('Choose another time.')).toBeVisible()
  expect(sent()).toEqual([])
  await userEvent.clear(screen.getByLabelText('Until'))
  await userEvent.type(screen.getByLabelText('Until'), '07:30')
  await click('Save')
  expect(await screen.findByText('Saved.')).toBeVisible()
  expect(sent()[0]?.body).toEqual({
    email: false,
    push: true,
    quietHours: { from: '22:00', to: '07:30' },
    remindHoursBefore: 2,
  })
  expect(introduced()[0]?.body).toEqual({
    language: 'en',
    timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  })
  expect(screen.getByText(/^Cannot show notifications/)).toBeVisible()
})

test('this browser is turned on and off', async () => {
  const state = browser()
  const { sent } = start('/notifications', {
    [PREFERENCES]: () => json(wanted),
    'GET /notification/v1/push-key': () => json({ publicKey: 'the-key' }),
    [SUBSCRIBE]: () => json({ id: uuid(1) }),
    [`DELETE /notification/v1/me/push-subscriptions/${uuid(1)}`]: noContent,
  })
  await click('Turn on here')
  expect(await screen.findByText(/^Shows your notifications/)).toBeVisible()
  expect(state.key).toBe('the-key')
  expect(sent().map(({ body }) => body)).toEqual([
    { endpoint: 'https://push.example/1', keys: { p256dh: 'p', auth: 'a' } },
  ])
  await click('Turn off here')
  expect(await screen.findByText('Does not show notifications.')).toBeVisible()
  expect(sent().at(-1)?.to).toMatch(/^DELETE/)
  expect(state.current).toBeNull()
})

test('a browser that the service refuses is not left subscribed', async () => {
  const state = browser()
  start('/notifications', {
    [PREFERENCES]: () => json(wanted),
    'GET /notification/v1/push-key': () => json({ publicKey: 'the-key' }),
    [SUBSCRIBE]: () => problem(409, 'notification.too-many-browsers'),
  })
  await click('Turn on here')
  expect(await screen.findByRole('alert')).toHaveTextContent(/ten browsers/)
  expect(state.current).toBeNull()
})

test('who says no to the browser gets no messages and no error', async () => {
  const state = browser('denied')
  const { sent } = start('/notifications', {
    [PREFERENCES]: () => json(wanted),
    'GET /notification/v1/push-key': () => json({ publicKey: 'the-key' }),
  })
  await click('Turn on here')
  await vi.waitFor(() => {
    expect(screen.getByRole('button', { name: 'Turn on here' })).toBeEnabled()
  })
  expect(state.current).toBeNull()
  expect(sent()).toEqual([])
})

test('signing out takes the browser off, even when the service does not answer', async () => {
  savePreference('push-owner', PERSON)
  const state = browser('granted', true)
  const { sent, manager } = start('/notifications', {
    [PREFERENCES]: () => json(wanted),
    [SUBSCRIBE]: () => problem(503, 'platform.unavailable'),
  })
  const signOut = vi.spyOn(manager, 'signoutRedirect').mockImplementation(() => {
    expect(state.current).toBeNull()
    return Promise.resolve()
  })
  // Their own browser shows the messages of this tenant too.
  await vi.waitFor(() => {
    expect(sent().length).toBeGreaterThan(0)
  })
  await click('Account of Demo Owner')
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Sign out' }))
  await vi.waitFor(() => {
    expect(signOut).toHaveBeenCalled()
  })
})

test('a browser that somebody else left subscribed shows nothing to who comes next', async () => {
  savePreference('push-owner', 'somebody-else')
  const state = browser('granted', true)
  const { sent, introduced } = start('/notifications', { [PREFERENCES]: () => json(wanted) })
  expect(await screen.findByText('Does not show notifications.')).toBeVisible()
  await vi.waitFor(() => {
    expect(introduced()).toHaveLength(1)
  })
  expect(state.current).toBeNull()
  expect(sent()).toEqual([])
})
