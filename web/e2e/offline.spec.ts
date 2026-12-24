import { expect, type Page } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const today = new Date().toLocaleDateString('sv')
const entry = (id: string, meal: string, amount: number) => ({
  id,
  meal,
  kind: 'FOOD',
  name: 'Yogur natural',
  brand: 'Casa',
  foodId: uuid(1),
  recipeId: null,
  amount,
  measure: 'G',
  nutrients: { energyKcal: amount * 0.6 },
  loggedAt: new Date().toISOString(),
})

/** A diary that remembers; `isAway` cuts it off. */
async function fakeDiary(page: Page) {
  const diary = {
    isAway: false,
    keys: [] as string[],
    entries: [entry(uuid(10), 'BREAKFAST', 125)],
  }
  await page.route('**/api/nutrition/v1/diary/**', async (route) => {
    const request = route.request()
    if (diary.isAway) {
      await route.abort()
    } else if (request.method() === 'POST') {
      const { meal, food } = request.postDataJSON() as { meal: string; food: { amount: number } }
      diary.keys.push((await request.headerValue('idempotency-key')) ?? '')
      diary.entries.push(entry(uuid(20), meal, food.amount))
      await route.fulfill({ status: 201, json: { id: uuid(20) } })
    } else {
      const date = new URL(request.url()).pathname.split('/').at(-1)
      const entries = date === today ? diary.entries : []
      const energyKcal = entries.reduce((sum, { nutrients }) => sum + nutrients.energyKcal, 0)
      const totals = entries.length > 0 ? { energyKcal } : {}
      await route.fulfill({
        json: { date, canLog: true, target: null, entries, totals, incomplete: [] },
      })
    }
  })
  const consents = ['TERMS', 'PRIVACY_POLICY', 'HEALTH_DATA'].map((purpose, i) => ({
    ...{ purpose, required: i < 2, currentVersion: 1, inForce: true, decidedAt: null },
  }))
  await page.route('**/api/identity/v1/me', (route) =>
    diary.isAway ? route.abort() : route.fulfill({ json: { id: uuid(9), consents } }),
  )
  await page.route('**/realms/**', (route) => (diary.isAway ? route.abort() : route.fallback()))
  return diary
}

const button = (page: Page, name: RegExp) => page.getByRole('button', { name })

test('the diary opens and takes entries without a connection', async ({ page, context }) => {
  const diary = await fakeDiary(page)
  await page.goto('/diary')
  await signIn(page)
  await button(page, /^Keep the diary on this device$/).click()
  await expect(page.getByText(/This device keeps the last seven days/)).toBeVisible()
  await expect
    .poll(() =>
      page.evaluate(async () => (await (await caches.open('vivara-files')).keys()).length),
    )
    .toBeGreaterThan(10)

  await context.setOffline(true)
  diary.isAway = true
  await page.goto('/diary')
  await expect(page.getByText(/There is no connection/)).toBeVisible()
  await page.getByRole('link', { name: 'Add to Lunch' }).click()
  await button(page, /^Add Yogur natural$/).click()
  await page.getByLabel('Amount (g)').fill('200')
  await button(page, /^Add to diary$/).click()
  await expect(page.getByText('Casa · 200 g · waits')).toBeVisible()
  await page.reload()
  await expect(page.getByText('Casa · 200 g · waits')).toBeVisible()
  expect(await violations(page)).toEqual([])
  expect(await overflow(page)).toBe(0)

  diary.isAway = false
  await context.setOffline(false)
  await expect(page.getByText('Casa · 200 g', { exact: true })).toBeVisible()
  await expect(page.getByText(/There is no connection/)).toHaveCount(0)
  expect(diary.keys).toHaveLength(1)

  await button(page, /^Account of/).click()
  await page.getByRole('menuitem', { name: 'Sign out' }).click()
  await expect(page.getByText('Signed out')).toBeVisible()
  await page.goto('/')
  await expect
    .poll(() =>
      page.evaluate(async () => {
        const opening = indexedDB.open('vivara-diary', 1)
        const database = await new Promise<IDBDatabase>((resolve) => {
          opening.onsuccess = () => {
            resolve(opening.result)
          }
        })
        const count = database.transaction('kept').objectStore('kept').count()
        const records = await new Promise((resolve) => {
          count.onsuccess = () => {
            resolve(count.result)
          }
        })
        database.close()
        return { records, files: await caches.has('vivara-files') }
      }),
    )
    .toEqual({ records: 0, files: false })
})
