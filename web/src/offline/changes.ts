import type { ChangeEntry, CopyEntries, Day, Entry, LogFood } from '@/api/client'
import { plusDays, today } from '@/lib/dates'

/** One thing that somebody did in the diary without a connection. */
interface Waiting {
  /** The idempotency key it is sent with, however often. */
  key: string
  date: string
  /** It has been sent at least once and nobody knows whether it arrived. */
  tried: boolean
  /** Why the service does not want it. The person decides what happens then. */
  refused?: string
}
export type Change = Waiting &
  (
    | { kind: 'log'; body: LogFood; entry: Entry }
    | { kind: 'copy'; body: CopyEntries; entries: Entry[] }
    | { kind: 'change'; id: string; body: ChangeEntry; entry: Entry }
    | { kind: 'remove'; id: string; entry: Entry }
  )

/** What a device keeps of the diary of one person in one tenant. */
export interface Kept {
  owner: string
  days: Record<string, Day>
  /** Oldest first. */
  changes: Change[]
}

export const DAYS = 7

/** The days that are kept, newest first. */
export const keptDays = (now = today()) =>
  Array.from({ length: DAYS }, (_, ago) => plusDays(now, -ago))

/** With this day; those that got too old go, unless something waits there. */
export function withDay(kept: Kept, day: Day, now = today()): Kept {
  const wanted = new Set([...keptDays(now), ...kept.changes.map(({ date }) => date)])
  const days = Object.fromEntries(
    Object.entries({ ...kept.days, [day.date]: day }).filter(([date]) => wanted.has(date)),
  )
  return { ...kept, days }
}

export type Shown = Entry & { waiting?: true }
export const isWaiting = (entry: Shown) => entry.waiting === true

/** The day as it will be once everything has arrived. */
export function withChanges(day: Day, changes: Change[]): Day {
  let entries: Shown[] = day.entries
  for (const change of changes) {
    if (change.refused || change.date !== day.date) continue
    if (change.kind === 'log' || change.kind === 'copy') {
      const added = change.kind === 'log' ? [change.entry] : change.entries
      entries = [...entries, ...added.map((entry) => ({ ...entry, waiting: true as const }))]
    } else if (change.kind === 'remove') {
      entries = entries.filter(({ id }) => id !== change.id)
    } else {
      entries = entries.map((entry) =>
        entry.id === change.id ? { ...changed(entry, change.body), waiting: true } : entry,
      )
    }
  }
  return entries === day.entries ? day : { ...day, entries, ...sum(entries) }
}

/** The day once this change has arrived, so that it stays right if the connection goes again at once. */
export function withArrived(kept: Kept, change: Change, id?: string): Kept {
  const changes = kept.changes.filter(({ key }) => key !== change.key)
  const day = kept.days[change.date]
  if (!day || day.entries.some((entry) => entry.id === id)) return { ...kept, changes }
  const own = change.kind === 'log' && id ? { ...change, entry: { ...change.entry, id } } : change
  const after = withChanges(day, [own])
  const entries = after.entries.map((entry: Shown) => {
    const plain = { ...entry }
    delete plain.waiting
    return plain
  })
  return { ...kept, changes, days: { ...kept.days, [day.date]: { ...after, entries } } }
}

function sum(entries: Entry[]): Pick<Day, 'totals' | 'incomplete'> {
  const totals: Record<string, number> = {}
  for (const { nutrients } of entries) {
    for (const [key, amount] of Object.entries(nutrients)) totals[key] = (totals[key] ?? 0) + amount
  }
  const incomplete = Object.keys(totals).filter((key) =>
    entries.some(({ nutrients }) => nutrients[key] === undefined),
  )
  return { totals, incomplete }
}

const scaled = (nutrients: Entry['nutrients'], by: number) =>
  Object.fromEntries(Object.entries(nutrients).map(([key, amount]) => [key, amount * by]))

/** An entry after a change of it. */
export function changed(entry: Entry, { meal, amount, quick }: ChangeEntry): Entry {
  if (entry.kind === 'QUICK' && quick) {
    const { name = null, ...nutrients } = quick
    return { ...entry, meal, name, nutrients }
  }
  if (amount === undefined || !entry.amount) return { ...entry, meal }
  return { ...entry, meal, amount, nutrients: scaled(entry.nutrients, amount / entry.amount) }
}

/** Foods and recipes of the days that are kept, each once, the last ones first. */
export function lately(days: Record<string, Day>): Entry[] {
  const seen = new Map<string, Entry>()
  const all = Object.values(days).flatMap(({ entries }) => entries)
  for (const entry of all.toSorted((a, b) => b.loggedAt.localeCompare(a.loggedAt))) {
    const what = entry.foodId ?? entry.recipeId
    if (what && entry.amount && !seen.has(what)) seen.set(what, entry)
  }
  return [...seen.values()]
}

/** What to send to log the same once more. */
function again({ meal, kind, name, foodId, recipeId, amount, nutrients }: Entry): LogFood {
  if (kind === 'FOOD' && foodId && amount) return { meal, food: { id: foodId, amount } }
  if (kind === 'RECIPE' && recipeId && amount) {
    return { meal, recipe: { id: recipeId, portions: amount } }
  }
  const { energyKcal = 0, proteinG, carbohydrateG, fatG } = nutrients
  return {
    meal,
    quick: {
      energyKcal,
      ...(proteinG !== undefined && { proteinG }),
      ...(carbohydrateG !== undefined && { carbohydrateG }),
      ...(fatG !== undefined && { fatG }),
      ...(name && { name }),
    },
  }
}

/** The entry that a request will make; undefined for a food that this device knows nothing about. */
export function entryOf(body: LogFood, days: Record<string, Day>, id: string): Entry | undefined {
  const { meal, food, recipe, quick } = body
  const loggedAt = new Date().toISOString()
  if (quick) {
    const { name = null, ...nutrients } = quick
    const nothing = { brand: null, foodId: null, recipeId: null, amount: null, measure: null }
    return { ...nothing, id, meal, kind: 'QUICK', name, nutrients, loggedAt }
  }
  const what = food?.id ?? recipe?.id
  const amount = food?.amount ?? recipe?.portions
  const known = lately(days).find(({ foodId, recipeId }) => (foodId ?? recipeId) === what)
  if (!known || !amount) return undefined
  return { ...changed(known, { meal, amount }), id, loggedAt }
}

/** Puts a change where it belongs. An entry that never left is changed or removed in its place. */
export function withChange(kept: Kept, change: Change): Kept {
  if (change.kind === 'log' || change.kind === 'copy') {
    // The same request once more.
    if (kept.changes.some(({ key }) => key === change.key)) return kept
    return { ...kept, changes: [...kept.changes, change] }
  }
  const isOwn = (one: Change) => one.kind === 'log' && one.entry.id === change.id
  if (kept.changes.some(isOwn)) {
    const changes = kept.changes.flatMap((one) => {
      if (one.kind !== 'log' || !isOwn(one)) return [one]
      if (change.kind === 'remove') return []
      const entry = changed(one.entry, change.body)
      return [{ ...one, entry, body: again(entry) }]
    })
    return { ...kept, changes }
  }
  // The last change of an entry says everything about it.
  const others = kept.changes.filter((one) => !('id' in one) || one.id !== change.id)
  return { ...kept, changes: [...others, change] }
}

export const waitingOf = (kept: Kept | undefined) =>
  kept?.changes.filter(({ refused }) => !refused) ?? []
