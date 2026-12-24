import { expect, test } from 'vitest'
import { day, DATE, entry, uuid } from '@/test/nutrition'
import {
  entryOf,
  isWaiting,
  keptDays,
  lately,
  withChange,
  withChanges,
  withDay,
  type Change,
  type Kept,
} from './changes'

const how = (n: number) => ({ key: `key-${n}`, date: DATE, tried: false })
const kept = (change: Partial<Kept> = {}): Kept => ({
  owner: '1 a',
  days: {},
  changes: [],
  ...change,
})
const added = entry({ id: 'own', amount: 100, nutrients: { energyKcal: 60 } })
const log: Change = {
  ...how(1),
  kind: 'log',
  body: { meal: 'BREAKFAST', food: { id: uuid(1), amount: 100 } },
  entry: added,
}

test('the days of a week are kept, and older ones only while something waits there', () => {
  const now = '2026-12-10'
  expect(keptDays(now)).toEqual(expect.arrayContaining([now, '2026-12-04']))
  const old = kept({ days: { '2026-12-02': day({ date: '2026-12-02' }), [DATE]: day() } })
  const fresh = day({ date: now })

  expect(Object.keys(withDay(old, fresh, now).days)).toEqual([now])
  expect(Object.keys(withDay({ ...old, changes: [log] }, fresh, now).days)).toEqual([DATE, now])
})

test('a day shows what waits, and its sums follow', () => {
  const before = day({ entries: [entry(), entry({ id: uuid(11) })], totals: { energyKcal: 300 } })
  const shown = withChanges(before, [
    log,
    {
      ...how(2),
      kind: 'change',
      id: uuid(10),
      body: { meal: 'LUNCH', amount: 500 },
      entry: entry(),
    },
    { ...how(3), kind: 'remove', id: uuid(11), entry: entry() },
    { ...how(4), kind: 'copy', body: { from: '2026-11-30' }, entries: [entry({ id: 'copied' })] },
    { ...log, key: 'other day', date: '2026-12-02' },
    { ...log, key: 'refused', refused: 'platform.validation-failed' },
  ])

  expect(shown.entries.map((it) => [it.id, it.meal, it.amount, isWaiting(it)])).toEqual([
    [uuid(10), 'LUNCH', 500, true],
    ['own', 'BREAKFAST', 100, true],
    ['copied', 'BREAKFAST', 250, true],
  ])
  expect(shown.totals).toEqual({ energyKcal: 510, proteinG: 24 })
  expect(shown.incomplete).toEqual(['proteinG'])
  expect(withChanges(before, [])).toBe(before)
})

test('an entry that never left is changed and removed in its place', () => {
  const change = { ...how(2), id: 'own', entry: added }
  const more = withChange(kept({ changes: [log] }), {
    ...change,
    kind: 'change',
    body: { meal: 'DINNER', amount: 200 },
  })

  expect(more.changes).toMatchObject([
    {
      key: 'key-1',
      body: { meal: 'DINNER', food: { id: uuid(1), amount: 200 } },
      entry: { meal: 'DINNER', amount: 200, nutrients: { energyKcal: 120 } },
    },
  ])
  expect(withChange(more, { ...change, kind: 'remove' }).changes).toEqual([])
})

test('of an entry on the server only the last change is sent', () => {
  const change = { id: uuid(10), entry: entry() }
  const first = withChange(kept({ changes: [log] }), {
    ...how(2),
    ...change,
    kind: 'change',
    body: { meal: 'DINNER' },
  })
  const second = withChange(first, { ...how(3), ...change, kind: 'remove' })

  expect(second.changes.map(({ key }) => key)).toEqual(['key-1', 'key-3'])
  expect(withChange(second, log)).toBe(second)
})

test('foods of the last days can be eaten again, once each', () => {
  const recipe = entry({
    id: uuid(12),
    kind: 'RECIPE',
    foodId: null,
    recipeId: uuid(2),
    amount: 2,
    measure: null,
    nutrients: { energyKcal: 800 },
    loggedAt: '2026-12-02T08:00:00Z',
  })
  const quick = entry({ id: uuid(13), kind: 'QUICK', foodId: null, amount: null })
  const days = { [DATE]: day({ entries: [entry(), entry({ id: uuid(11) }), recipe, quick] }) }

  expect(lately(days).map(({ id }) => id)).toEqual([uuid(12), uuid(10)])
  expect(entryOf({ meal: 'SNACK', recipe: { id: uuid(2), portions: 1 } }, days, 'a')).toMatchObject(
    { id: 'a', meal: 'SNACK', amount: 1, nutrients: { energyKcal: 400 } },
  )
  expect(entryOf({ meal: 'SNACK', food: { id: uuid(9), amount: 1 } }, days, 'a')).toBeUndefined()
  expect(
    entryOf({ meal: 'SNACK', quick: { energyKcal: 90, name: 'Bar' } }, days, 'a'),
  ).toMatchObject({ kind: 'QUICK', name: 'Bar', nutrients: { energyKcal: 90 } })
})

test('a quick entry that waits keeps its numbers when only the meal changes', () => {
  const nutrients = { energyKcal: 90, proteinG: 1, carbohydrateG: 2, fatG: 3 }
  const quick = { ...nutrients, name: 'Bar' }
  const waits: Change = {
    ...how(1),
    kind: 'log',
    body: { meal: 'SNACK', quick },
    entry: { ...added, kind: 'QUICK', name: 'Bar', foodId: null, amount: null, nutrients },
  }
  const next = withChange(kept({ changes: [waits] }), {
    ...how(2),
    kind: 'change',
    id: 'own',
    entry: added,
    body: { meal: 'LUNCH' },
  })

  expect(next.changes).toMatchObject([{ body: { meal: 'LUNCH', quick } }])
})
