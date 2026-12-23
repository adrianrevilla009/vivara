import { render } from '@testing-library/react'
import type { Day, Entry, Food, Goal } from '@/api/client'
import { App } from '@/app'
import { consent, json, me, noContent, stubRoutes } from './fakes'
import { open, resumed, TENANT } from './app'

export const DATE = '2026-12-01'
export const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`

export const GOAL: Goal = { energyKcal: 2000, proteinG: 100, carbohydrateG: 250, fatG: 67 }

export const milk: Food = {
  id: uuid(1),
  name: 'Milk',
  otherName: null,
  brand: 'Casa',
  barcode: null,
  basis: 'ML',
  nutrition: { energyKcal: 60, proteinG: 3.2 },
  servings: [{ label: 'cup', amount: 250 }],
  origin: { source: 'OPEN_FOOD_FACTS', sourceId: '1', licence: 'ODbL-1.0', shared: null },
}

export const entry = (change: Partial<Entry> = {}): Entry => ({
  id: uuid(10),
  meal: 'BREAKFAST',
  kind: 'FOOD',
  name: 'Milk',
  brand: 'Casa',
  foodId: milk.id,
  recipeId: null,
  amount: 250,
  measure: 'ML',
  nutrients: { energyKcal: 150, proteinG: 8 },
  loggedAt: '2026-12-01T08:00:00Z',
  ...change,
})

export const day = (change: Partial<Day> = {}): Day => ({
  date: DATE,
  canLog: true,
  target: null,
  entries: [],
  totals: {},
  incomplete: [],
  ...change,
})

/** The whole app at an address, for somebody who agreed to everything needed. */
export function start(
  path: string,
  routes: Parameters<typeof stubRoutes>[0],
  { agreed = true, perms = [] as string[] } = {},
) {
  const person = { agreed }
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => {
      const consents = me().consents.filter(({ purpose }) => purpose !== 'HEALTH_DATA')
      return json({ ...me(), consents: [...consents, consent('HEALTH_DATA', person.agreed)] })
    },
    'PUT /identity/v1/me/consents/HEALTH_DATA': () => {
      person.agreed = true
      return noContent()
    },
    'GET /tenant/v1/me/tenants': () => json({ items: [] }),
    [`GET /nutrition/v1/diary/${DATE}`]: () => json(day()),
    ...routes,
  })
  const manager = open(path)
  resumed(manager, () => ({ tid: TENANT, perms }))
  render(<App userManager={manager} />)
  /** What was sent to change something. */
  return () => sent.filter(({ to }) => !to.startsWith('GET') && !/\/v1\/me(\/contact)?$/.test(to))
}
