import { useSyncExternalStore } from 'react'
import type { Kept } from './changes'

/** Where the diary waits on the device: one record, so that every change of it is whole. */
export interface Storage {
  read: () => Promise<Kept | undefined>
  /** Reads, changes and writes with nobody in between, not even another tab. Undefined empties it. */
  update: (change: (kept: Kept | undefined) => Kept | undefined) => Promise<Kept | undefined>
}

const NAME = 'vivara-diary'
const STORE = 'kept'

const done = <T>(request: IDBRequest<T>) =>
  new Promise<T>((resolve, reject) => {
    request.onsuccess = () => {
      resolve(request.result)
    }
    request.onerror = () => {
      reject(request.error ?? new Error('IndexedDB'))
    }
  })

async function within<T>(mode: IDBTransactionMode, work: (store: IDBObjectStore) => Promise<T>) {
  const opening = indexedDB.open(NAME, 1)
  opening.onupgradeneeded = () => {
    opening.result.createObjectStore(STORE)
  }
  const database = await done(opening)
  try {
    const transaction = database.transaction(STORE, mode)
    const ended = new Promise<void>((resolve, reject) => {
      transaction.oncomplete = () => {
        resolve()
      }
      transaction.onabort = () => {
        reject(transaction.error ?? new Error('IndexedDB'))
      }
    })
    const [result] = await Promise.all([work(transaction.objectStore(STORE)), ended])
    return result
  } finally {
    database.close()
  }
}

const read = (store: IDBObjectStore) => done(store.get(STORE) as IDBRequest<Kept | undefined>)

const indexed: Storage = {
  read: () => within('readonly', read),
  update: (change) =>
    within('readwrite', async (store) => {
      const next = change(await read(store))
      if (next) await done(store.put(next, STORE))
      else await done(store.delete(STORE))
      return next
    }),
}

let storage = indexed
let snapshot: Kept | undefined
let isOffline = false
const listeners = new Set<() => void>()
const tell = () => {
  for (const listener of listeners) listener()
}
const channel = 'BroadcastChannel' in globalThis ? new BroadcastChannel(NAME) : undefined
channel?.addEventListener('message', () => void look())

/** Reads what another tab or an earlier visit left. A browser without a storage keeps nothing. */
export async function look() {
  snapshot = await storage.read().catch(() => undefined)
  tell()
  return snapshot
}

export async function update(change: Parameters<Storage['update']>[0]) {
  snapshot = await storage.update(change)
  tell()
  channel?.postMessage('changed')
  return snapshot
}

/** For tests, which have no IndexedDB. */
export function setStorage(other: Storage) {
  storage = other
}

const subscribe = (listener: () => void) => {
  listeners.add(listener)
  window.addEventListener('online', listener)
  window.addEventListener('offline', listener)
  return () => {
    listeners.delete(listener)
    window.removeEventListener('online', listener)
    window.removeEventListener('offline', listener)
  }
}

export const current = () => snapshot

/** What this device keeps, if somebody wanted it to. */
export const useKept = () => useSyncExternalStore(subscribe, current)

/** A browser that says it is online can still be in a basement: the last request knows better. */
export function noteConnection(isLost: boolean) {
  if (isOffline === isLost) return
  isOffline = isLost
  tell()
}
export const hasNoConnection = () => isOffline || !navigator.onLine
export const useNoConnection = () => useSyncExternalStore(subscribe, hasNoConnection)
