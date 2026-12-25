import type { ChangeEntry, CopyEntries, Day, LogFood, NutritionPaths } from '@/api/client'
import type { Client } from 'openapi-fetch'
import {
  entryOf,
  keptDays,
  waitingOf,
  withArrived,
  withChange,
  withChanges,
  withDay,
} from './changes'
import type { Change, Kept } from './changes'
import { hasNoConnection, look, noteConnection, update } from './device'

type Send = (request: Request) => Promise<Response>
const json = (body: unknown, status = 200) => Response.json(body, { status })
const refusal = (code: string) => json({ code, title: code, status: 409 }, 409)
const nothing = () => new Response(null, { status: 204 })
const isWanted = (kept: Kept | undefined, owner: string | undefined) =>
  kept !== undefined && (owner === undefined || kept.owner === owner)

/**
 * Stands between the pages and the diary service. Days that arrive are kept, and without a connection the pages
 * get them back, with what was changed since. Such changes wait here and are sent by `sendWaiting`.
 * `owner` is who is signed in and where; nobody is without a connection.
 */
export async function throughDevice(
  request: Request,
  owner: string | undefined,
  send: Send,
): Promise<Response> {
  const kept = await look()
  const asked = /\/v1\/(diary|entries)\/([^/]+)(\/entries|\/copies)?$/.exec(request.url)
  if (!kept || !isWanted(kept, owner) || !asked) return send(request)
  const [, what, name = '', more] = asked
  if (what === 'diary' && request.method === 'GET') return readDay(request, name, send)
  const key = request.headers.get('Idempotency-Key') ?? crypto.randomUUID()
  const change = async (tried: boolean) => {
    if (what === 'entries') return changeEntry(request, key, name)
    const keep = more === '/copies' ? copy : log
    return keep(request, { key, date: name, tried })
  }
  // What waits goes first, so that everything arrives in order.
  if (hasNoConnection() || waitingOf(kept).length > 0) return (await change(false)) ?? send(request)
  try {
    return await send(request.clone())
  } catch (error) {
    noteConnection(true)
    // Perhaps only the answer was lost. With the same key it counts once.
    const answer = await change(true)
    if (answer) return answer
    throw error
  }
}

async function readDay(request: Request, date: string, send: Send) {
  let response: Response
  try {
    response = await send(request)
    noteConnection(false)
  } catch (error) {
    if (request.signal.aborted) throw error
    noteConnection(true)
    const kept = await look()
    const day = kept?.days[date]
    if (day) return json(withChanges(day, kept.changes))
    throw error
  }
  if (!response.ok) return response
  const day = (await response.json()) as Day
  // Without the consent nothing stays on the device.
  const now = await update((kept) => (kept && day.canLog ? withDay(kept, day) : undefined))
  return json(withChanges(day, now?.changes ?? []))
}

type How = Pick<Change, 'key' | 'date' | 'tried'>

const isThere = (kept: Kept | undefined, { key }: How) =>
  kept?.changes.find((change) => change.key === key)

async function log(request: Request, how: How) {
  const body = (await request.clone().json()) as LogFood
  const id = crypto.randomUUID()
  const now = await update((kept) => {
    const entry = kept && entryOf(body, kept.days, id)
    return entry ? withChange(kept, { ...how, kind: 'log', body, entry }) : kept
  })
  return isThere(now, how) ? json({ id }, 201) : undefined
}

async function copy(request: Request, how: How) {
  const body = (await request.clone().json()) as CopyEntries
  const now = await update((kept) => {
    const day = kept?.days[body.from]
    if (!kept || !day) return kept
    const entries = withChanges(day, kept.changes)
      .entries.filter(({ meal }) => !body.meal || meal === body.meal)
      .map((entry) => ({ ...entry, id: crypto.randomUUID(), loggedAt: new Date().toISOString() }))
    return entries.length > 0 ? withChange(kept, { ...how, kind: 'copy', body, entries }) : kept
  })
  if (!now?.days[body.from]) return undefined
  const copied = isThere(now, how)
  return json({ entries: copied?.kind === 'copy' ? copied.entries.length : 0 }, 201)
}

async function changeEntry(request: Request, key: string, id: string) {
  const body = request.method === 'PUT' ? ((await request.clone().json()) as ChangeEntry) : null
  let answer = refusal('platform.not-found')
  await update((kept) => {
    const isOwn = (change: Change) =>
      (change.kind === 'log' && change.entry.id === id) ||
      (change.kind === 'copy' && change.entries.some((it) => it.id === id))
    const sent = kept?.changes.find(isOwn)
    if (sent?.kind === 'copy' || sent?.tried) {
      // It may have arrived under a name that this device does not know yet.
      answer = refusal('offline.on-its-way')
      return kept
    }
    const day = Object.values(kept?.days ?? {}).find((it) => it.entries.some((e) => e.id === id))
    const own = sent?.kind === 'log' ? sent.entry : undefined
    const entry = own ?? day?.entries.find((it) => it.id === id)
    const date = sent?.date ?? day?.date
    if (!kept || !entry || !date) return kept
    answer = nothing()
    const change = { key, date, tried: false, id, entry }
    return withChange(
      kept,
      body ? { ...change, kind: 'change', body } : { ...change, kind: 'remove' },
    )
  })
  return answer
}

/** Who is signed in, and in which tenant. */
export const ownerOf = ({ sub, tid }: { sub: string; tid?: unknown }) => `${sub} ${String(tid)}`

/** Somebody wants the diary on this device from now on. */
export const keepFor = (owner: string) =>
  update((kept) => (kept?.owner === owner ? kept : { owner, days: {}, changes: [] }))

/** Nothing stays, whatever still waited. */
export const forget = async () => {
  await update(() => undefined).catch(() => undefined)
}

/** Another person, or another tenant, finds nothing of the last one. */
export const forgetOthers = (owner: string) =>
  update((kept) => (kept?.owner === owner ? kept : undefined)).catch(() => undefined)

export const discard = (key: string) =>
  update((kept) => kept && { ...kept, changes: kept.changes.filter((it) => it.key !== key) })

/** A refused change goes to the end, as a new one. */
export const tryAgain = (key: string) =>
  update((kept) => {
    const refused = kept?.changes.find((it) => it.key === key)
    if (!kept || !refused) return kept
    const change = { ...refused, key: crypto.randomUUID(), tried: false }
    delete change.refused
    return { ...kept, changes: [...kept.changes.filter((it) => it.key !== key), change] }
  })

/** Loads the days that a basement will be asked for, for as long as there is a connection. */
export async function fetchDays(diary: Client<NutritionPaths>, dates = keptDays()) {
  for (const date of dates) {
    await diary.GET('/v1/diary/{date}', { params: { path: { date } } })
    if (hasNoConnection()) return
  }
}

const TRY_LATER = new Set([401, 408, 425, 429])

/**
 * Sends what waits, one after the other. Stops when the connection or the service is away. Returns the days about
 * which something was decided. Only one tab does it at a time.
 */
export async function sendWaiting(
  direct: Client<NutritionPaths>,
  owner: string,
): Promise<string[]> {
  return navigator.locks.request('vivara-diary', { ifAvailable: true }, async (lock) => {
    const decided = new Set<string>()
    while (lock) {
      const next = await take(owner)
      const answer = next && (await sendOne(direct, next).catch(() => undefined))
      if (next) noteConnection(!answer)
      if (!next || !answer) break
      const { response, error, data } = answer
      if (TRY_LATER.has(response.status) || response.status >= 500) break
      const isGone = next.kind === 'remove' && response.status === 404
      if (response.ok || isGone) {
        const id = data && 'id' in data ? data.id : undefined
        await update((kept) => kept && withArrived(kept, next, id))
      } else {
        const refused = error?.code ?? `HTTP ${response.status}`
        await update((kept) => kept && marked(kept, next.key, { refused }))
      }
      decided.add(next.date)
    }
    return [...decided]
  })
}

/** The next change to send. From this moment on it cannot be changed under way. */
async function take(owner: string) {
  const first = (kept: Kept | undefined) => (isWanted(kept, owner) ? waitingOf(kept)[0] : undefined)
  const now = await update((kept) => {
    const next = first(kept)
    return kept && next ? marked(kept, next.key, { tried: true }) : kept
  })
  return first(now)
}

const marked = (kept: Kept, key: string, how: Partial<Pick<Change, 'tried' | 'refused'>>) => ({
  ...kept,
  changes: kept.changes.map((it) => (it.key === key ? { ...it, ...how } : it)),
})

function sendOne(direct: Client<NutritionPaths>, change: Change) {
  if (change.kind === 'log' || change.kind === 'copy') {
    const params = { path: { date: change.date }, header: { 'Idempotency-Key': change.key } }
    return change.kind === 'log'
      ? direct.POST('/v1/diary/{date}/entries', { params, body: change.body })
      : direct.POST('/v1/diary/{date}/copies', { params, body: change.body })
  }
  const params = { path: { id: change.id } }
  return change.kind === 'remove'
    ? direct.DELETE('/v1/entries/{id}', { params })
    : direct.PUT('/v1/entries/{id}', { params, body: change.body })
}
