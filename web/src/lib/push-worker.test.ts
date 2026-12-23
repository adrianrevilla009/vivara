import { readFileSync } from 'node:fs'
import { expect, test, vi } from 'vitest'

type Handler = (event: unknown) => void

/** Runs the worker as a browser would, with a stand-in for its global. */
function worker() {
  const handlers: Record<string, Handler> = {}
  const self = {
    addEventListener: (name: string, handler: Handler) => (handlers[name] = handler),
    location: { origin: 'https://app.vivara.example' },
    registration: { showNotification: vi.fn() },
    clients: { openWindow: vi.fn() },
  }
  // eslint-disable-next-line @typescript-eslint/no-implied-eval, @typescript-eslint/no-unsafe-call -- the worker is a script, not a module
  new Function('self', readFileSync('public/push-worker.js', 'utf8'))(self)
  return { ...self, send: (name: string, event: object) => handlers[name]?.(event) }
}

test('a message is shown, and its page opens on a click', () => {
  const { send, registration, clients } = worker()
  const message = { title: 'Yoga', body: 'At 18:00', tag: 't', url: '/bookings' }
  send('push', { data: { json: () => message }, waitUntil: vi.fn() })
  expect(registration.showNotification).toHaveBeenCalledWith('Yoga', {
    body: 'At 18:00',
    tag: 't',
    icon: '/favicon.svg',
    data: { url: '/bookings' },
  })
  const close = vi.fn()
  send('notificationclick', {
    notification: { close, data: { url: '/bookings' } },
    waitUntil: vi.fn(),
  })
  expect(close).toHaveBeenCalled()
  expect(clients.openWindow).toHaveBeenCalledWith('https://app.vivara.example/bookings')
})

test.each(['https://evil.example/', '//evil.example', 'javascript:alert(1)'])(
  'a click never leaves the app for %s',
  (url) => {
    const { send, clients } = worker()
    send('notificationclick', {
      notification: { close: vi.fn(), data: { url } },
      waitUntil: vi.fn(),
    })
    expect(clients.openWindow).not.toHaveBeenCalled()
  },
)
