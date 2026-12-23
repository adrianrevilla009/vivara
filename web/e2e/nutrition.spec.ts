import type { Page } from '@playwright/test'
import { expect } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const goal = { energyKcal: 2000, proteinG: 100, carbohydrateG: 250, fatG: 67 }
const lentils = {
  id: uuid(1),
  name: 'Lentejas pardinas cocidas con verduras',
  otherName: null,
  brand: 'Huerta del Norte',
  barcode: null,
  basis: 'G',
  nutrition: { energyKcal: 116, proteinG: 9, carbohydrateG: 20, fatG: 0.4, fiberG: 7.9 },
  servings: [{ label: 'plato', amount: 250 }],
  origin: { source: 'OPEN_FOOD_FACTS', sourceId: '1', licence: 'ODbL-1.0', shared: null },
}
const summary = {
  id: uuid(2),
  name: 'Lentejas de la abuela',
  portions: 4,
  shared: true,
  mine: true,
  perPortion: { energyKcal: 412.5, proteinG: 21.3, carbohydrateG: 48, fatG: 12.1 },
}

/** Plays the food catalog, the diary and the query service; what is logged shows up in the day. */
async function fakeNutrition(page: Page) {
  const photos: Buffer[] = []
  const entries = [
    {
      id: uuid(10),
      meal: 'BREAKFAST',
      kind: 'FOOD',
      name: 'Pan integral de centeno con semillas de calabaza',
      brand: 'Panadería Sol',
      foodId: uuid(3),
      recipeId: null,
      amount: 60,
      measure: 'G',
      nutrients: { energyKcal: 148, proteinG: 5.1, carbohydrateG: 26, fatG: 1.9 },
      loggedAt: '2026-12-01T08:00:00Z',
    },
  ]
  const consents = ['TERMS', 'PRIVACY_POLICY', 'HEALTH_DATA'].map((purpose, i) => ({
    purpose,
    required: i < 2,
    currentVersion: 1,
    inForce: true,
    decidedAt: '2026-12-01T10:30:00Z',
  }))
  await page.route('**/api/identity/v1/me', (route) =>
    route.fulfill({ json: { id: uuid(9), consents } }),
  )
  await page.route('**/api/food-catalog/v1/foods?*', (route) =>
    route.fulfill({ json: { items: [lentils, { ...lentils, id: uuid(4), brand: null }] } }),
  )
  await page.route('**/api/photo-analysis/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('/allowance')) {
      await route.fulfill({ json: { leftToday: 29, leftThisMonth: 640 } })
    } else if (path.endsWith('/photos')) {
      photos.push(route.request().postDataBuffer() ?? Buffer.alloc(0))
      await route.fulfill({ status: 202, json: { id: uuid(50) } })
    } else {
      const candidates = [
        { name: 'Lentejas con verduras', grams: 250, confidence: 82 },
        { name: 'Pan', grams: 40, confidence: 35 },
      ]
      const read = { id: uuid(50), kind: 'PHOTO', state: 'READ', why: null, candidates }
      await route.fulfill({ json: read })
    }
  })
  await page.route('**/api/nutrition/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.split('/v1/')[1] ?? ''
    if (path.endsWith('/entries')) {
      const { meal } = request.postDataJSON() as { meal: string }
      const id = uuid(20 + entries.length)
      const nutrients = { energyKcal: 290, proteinG: 22.5, carbohydrateG: 50, fatG: 1 }
      const { name, brand } = lentils
      const [first] = entries
      if (!first) return
      entries.push({ ...first, id, meal, name, brand, amount: 250, nutrients })
      await route.fulfill({ status: 201, json: { id } })
    } else if (path.startsWith('diary/')) {
      const sum = (key: keyof typeof goal) =>
        entries.reduce((total, { nutrients }) => total + nutrients[key], 0)
      const totals = {
        energyKcal: sum('energyKcal'),
        proteinG: sum('proteinG'),
        carbohydrateG: sum('carbohydrateG'),
        fatG: sum('fatG'),
        fiberG: 9,
      }
      const target = { from: '2026-11-01', goal }
      const date = path.split('/')[1]
      const incomplete = ['fatG']
      await route.fulfill({ json: { date, canLog: true, target, entries, totals, incomplete } })
    } else if (path === 'recipes') {
      await route.fulfill({ json: { items: [summary], nextCursor: null } })
    } else if (path.startsWith('recipes/')) {
      const { id, name, brand } = lentils
      const food = { foodId: id, name, brand, amount: 400, measure: 'G', nutrients: {} }
      await route.fulfill({ json: { recipe: summary, ingredients: [food, food] } })
    } else {
      await route.fulfill({ status: 404 })
    }
  })
  await page.route('**/api/query-service/v1/nutrition/days?*', async (route) => {
    const from = new URL(route.request().url()).searchParams.get('from') ?? ''
    const days = [1850, 2210, 1720, 1990, 2380, 1640].map((energyKcal, i) => ({
      date: new Date(Date.parse(from) + i * 86_400_000).toISOString().slice(0, 10),
      entries: 4,
      totals: { energyKcal },
      incomplete: [],
      goal,
    }))
    const average = { energyKcal: 1965, proteinG: 92.4, carbohydrateG: 231, fatG: 70.2 }
    await route.fulfill({ json: { days, average, incomplete: ['fatG'] } })
  })
  return photos
}

test('a food is found and logged with the keyboard alone', async ({ page }) => {
  await fakeNutrition(page)
  await page.goto('/diary/2026-12-01')
  await signIn(page)

  await page.getByRole('link', { name: 'Add to Lunch' }).press('Enter')
  await page.getByLabel('Search by name or barcode').press('l')
  await page.keyboard.type('entejas')
  await page.getByRole('button', { name: /Huerta del Norte/ }).waitFor()
  await page.keyboard.press('Tab')
  // Desktop browsers without a barcode reader have no camera button in between.
  if (!(await page.getByRole('button', { name: /Huerta del Norte/ }).evaluate(isFocused))) {
    await page.keyboard.press('Tab')
  }
  await page.keyboard.press('Enter')
  await expect(page.getByRole('heading', { name: lentils.name })).toBeFocused()
  await page.keyboard.press('Tab')
  await expect(page.getByLabel('Amount')).toBeFocused()
  await page.keyboard.press('Enter')

  await expect(page.getByText('438 kcal of 2,000 kcal')).toBeVisible()
  await expect(page.getByRole('button', { name: `Change ${lentils.name}` })).toBeVisible()
})

/** A picture as a phone would take it. */
async function photoOf(page: Page, width: number, height: number) {
  const drawn = await page.evaluate(
    ([w, h]) => {
      const canvas = Object.assign(document.createElement('canvas'), { width: w, height: h })
      canvas.getContext('2d')?.fillRect(0, 0, 500, 500)
      return canvas.toDataURL('image/jpeg').split(',')[1] ?? ''
    },
    [width, height],
  )
  return { name: 'lunch.jpg', mimeType: 'image/jpeg', buffer: Buffer.from(drawn, 'base64') }
}

const isFocused = (element: Element) => element === document.activeElement

for (const scheme of ['light', 'dark'] as const) {
  test(`the nutrition screens are accessible and fit the screen (${scheme})`, async ({
    page,
  }, info) => {
    test.setTimeout(90_000)
    const photos = await fakeNutrition(page)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    await page.goto('/diary/2026-12-01')
    await signIn(page)
    const check = async (name: string) => {
      expect(await violations(page), name).toEqual([])
      expect(await overflow(page), name).toBeLessThanOrEqual(0)
      await page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true })
    }

    await page.getByText('Panadería Sol').waitFor()
    await page.getByRole('button', { name: /^Change Pan/ }).click()
    await page.getByText('More nutrients').click()
    await check('diary')

    await page.getByRole('link', { name: 'Add to Lunch' }).click()
    await page.getByLabel('Search by name or barcode').fill('lentejas')
    await page.getByRole('button', { name: /Huerta del Norte/ }).waitFor()
    await check('search')
    await page.getByRole('button', { name: /Huerta del Norte/ }).click()
    await check('amount')
    await page.getByRole('button', { name: 'Choose another food' }).click()
    await page.getByLabel('Search by name or barcode').fill('lentejas')
    await page.getByRole('button', { name: 'Add it as a food of your own' }).click()
    await page.getByRole('button', { name: 'Save' }).click()
    await check('new-food')
    await page.getByRole('button', { name: 'By hand' }).click()
    await check('quick')
    await page.getByRole('button', { name: 'Photo or words' }).click()
    await page.getByText('29 questions left today.').waitFor()
    await check('scan')
    const photo = await photoOf(page, 3000, 4000)
    await page.getByLabel('Choose a photo').setInputFiles(photo)
    await expect(page.getByText(/unsure/)).toBeVisible()
    await check('guesses')
    const sent = photos[0]
    if (!sent) throw new Error('No photo was sent')
    // A JPEG with the longest side of 1024: the frame header holds height, then width.
    const frame = sent.indexOf(Buffer.from([0xff, 0xc0]))
    expect([sent.readUInt16BE(frame + 5), sent.readUInt16BE(frame + 7)]).toEqual([1024, 768])
    await page.getByRole('button', { name: 'Recipe', exact: true }).click()
    await page.getByRole('button', { name: /^Add Lentejas/ }).waitFor()
    await check('choose-recipe')

    for (const [path, heading] of [
      ['/recipes', 'Recipes'],
      [`/recipes/${summary.id}`, summary.name],
      ['/recipes/new', 'New recipe'],
      ['/targets', 'Daily target'],
      ['/trends', 'Trends'],
    ] as const) {
      await page.goto(path)
      await page.getByRole('heading', { name: heading, level: 1 }).waitFor()
      if (path === '/trends') await page.getByText('Show as a table').click()
      if (path === '/targets') await page.getByRole('button', { name: 'Calculate' }).click()
      await check(path.slice(1).replace(/\W/g, '-'))
    }
  })
}
