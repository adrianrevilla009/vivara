import { readFileSync } from 'node:fs'
import { expect, test, vi } from 'vitest'

interface Event {
  request: { url: string; method: string; mode: string }
  respondWith: (response: Promise<unknown>) => void
}

const ORIGIN = 'https://app.vivara.example'
const FILES = ['/', '/config.json', '/assets/main.js']

/** Runs the worker with a network and a cache of its own. */
function worker(network: (path: string) => Promise<unknown>) {
  const handlers: Record<string, (event: unknown) => void> = {}
  const kept = new Map<string, unknown>()
  const cache = {
    keys: () => Promise.resolve([...kept.keys()].map((path) => ({ url: ORIGIN + path }))),
    addAll: async (requests: { url: string }[]) => {
      for (const { url } of requests) kept.set(url, await network(url))
    },
    delete: (path: string) => Promise.resolve(kept.delete(path)),
  }
  const globals = {
    self: {
      addEventListener: (name: string, handler: (event: unknown) => void) =>
        (handlers[name] = handler),
      location: { origin: ORIGIN },
    },
    caches: {
      open: () => Promise.resolve(cache),
      match: (path: string) => Promise.resolve(kept.get(path)),
      delete: () => {
        kept.clear()
        return Promise.resolve(true)
      },
    },
    fetch: (what: string | { url: string }) =>
      network(typeof what === 'string' ? what : what.url.replace(ORIGIN, '')),
    Request: class {
      constructor(readonly url: string) {}
    },
  }
  // eslint-disable-next-line @typescript-eslint/no-implied-eval, @typescript-eslint/no-unsafe-call -- the worker is a script, not a module
  new Function(...Object.keys(globals), readFileSync('public/worker.js', 'utf8'))(
    ...Object.values(globals),
  )
  return {
    kept,
    tell: async (data: string) => {
      let work: Promise<unknown> | undefined
      handlers.message?.({ data, waitUntil: (it: Promise<unknown>) => (work = it) })
      await work
    },
    /** The answer of the worker; undefined when it leaves the request alone. */
    ask: (path: string, mode = 'cors', method = 'GET') => {
      let answer: Promise<unknown> | undefined
      const request = { url: ORIGIN + path, mode, method }
      const event: Event = { request, respondWith: (it) => void (answer = it) }
      handlers.fetch?.(event)
      return answer
    },
  }
}

const online = (files = FILES) =>
  vi.fn((path: string): Promise<unknown> =>
    path === '/files.json'
      ? Promise.resolve({ ok: true, json: () => Promise.resolve(files) })
      : Promise.resolve(`network ${path}`),
  )

test('pages come from the network, and from the device without one', async () => {
  const network = online()
  const { tell, ask } = worker(network)
  await tell('keep')

  expect(await ask('/diary/2026-12-01', 'navigate')).toBe('network /diary/2026-12-01')
  network.mockRejectedValue(new TypeError('Failed to fetch'))
  expect(await ask('/diary/2026-12-01', 'navigate')).toBe('network /')
  expect(await ask('/config.json')).toBe('network /config.json')
  expect(await ask('/assets/main.js')).toBe('network /assets/main.js')
})

test('a network without an answer does not hold a page up for ever', async () => {
  const network = online()
  const { tell, ask } = worker(network)
  await tell('keep')
  network.mockReturnValue(new Promise(() => undefined))
  vi.useFakeTimers()

  const page = ask('/', 'navigate')
  await vi.advanceTimersByTimeAsync(4_000)

  expect(await page).toBe('network /')
  vi.useRealTimers()
})

test('a new version replaces the files, and what is there is not loaded again', async () => {
  const network = online()
  const { tell, kept } = worker(network)
  await tell('keep')
  network.mockClear()
  network.mockImplementation(online(['/', '/config.json', '/assets/main.js', '/assets/new.js']))
  await tell('keep')
  expect(network.mock.calls.flat()).not.toContain('/assets/main.js')

  network.mockImplementation(online(['/', '/assets/new.js']))
  await tell('keep')
  expect([...kept.keys()]).toEqual(['/', '/assets/new.js'])
  await tell('forget')
  expect(kept.size).toBe(0)
})

test('nothing is kept while nobody asked, and never what services answer', async () => {
  const { ask } = worker(online())

  expect(await ask('/', 'navigate')).toBe('network /')
  expect(await ask('/assets/main.js')).toBe('network /assets/main.js')
  expect(ask('/api/nutrition/v1/diary/2026-12-01')).toBeUndefined()
  expect(ask('/silent.html', 'navigate')).toBeUndefined()
  expect(ask('/root/', 'navigate')).toBeUndefined()
  expect(ask('/config.json', 'cors', 'POST')).toBeUndefined()
})
