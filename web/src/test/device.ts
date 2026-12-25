import { vi } from 'vitest'
import type { Kept } from '@/offline/changes'
import { look, noteConnection, setStorage } from '@/offline/device'

/** A device that keeps something in memory; jsdom has no IndexedDB and no locks. */
export async function device(kept?: Kept) {
  let stored = kept
  setStorage({
    read: () => Promise.resolve(structuredClone(stored)),
    update: (change) => {
      stored = structuredClone(change(structuredClone(stored)))
      return Promise.resolve(structuredClone(stored))
    },
  })
  let isBusy = false
  vi.stubGlobal('indexedDB', {})
  Object.defineProperty(navigator, 'locks', {
    configurable: true,
    value: {
      request: async (_: string, __: object, work: (lock: object | null) => Promise<unknown>) => {
        if (isBusy) return work(null)
        isBusy = true
        return work({}).finally(() => (isBusy = false))
      },
    },
  })
  const worker = { postMessage: vi.fn() }
  const registration = { active: worker }
  Object.defineProperty(navigator, 'serviceWorker', {
    configurable: true,
    value: {
      register: vi.fn().mockResolvedValue(registration),
      ready: Promise.resolve(registration),
      getRegistration: vi.fn().mockResolvedValue(registration),
    },
  })
  noteConnection(false)
  await look()
  return { stored: () => stored, told: () => worker.postMessage.mock.calls.flat() as string[] }
}

export function noDevice() {
  Reflect.deleteProperty(navigator, 'locks')
  Reflect.deleteProperty(navigator, 'serviceWorker')
}
