import { expect, test } from '@playwright/test'
import { join, leaveBehind, openTenant } from './people'

const run = crypto.randomUUID().slice(0, 8)
const ana = {
  email: `ana-${run}@example.com`,
  name: 'Ana',
  password: process.env.PERSON_PASSWORD ?? '',
}

// The second test goes on with the person of the first.
test.describe.configure({ mode: 'serial' })

// Phase 3 exit gate: from the consent to the trends, through all services.
test('a person logs what they eat and sees it in the trends', async ({ browser }) => {
  test.setTimeout(300_000)
  await openTenant(browser, `Centro ${run}`, ana.email)
  const page = await join(await browser.newContext(), ana)
  const food = `Lentejas ${crypto.randomUUID().slice(0, 8)}`
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const search = page.getByLabel('Search by name or barcode')

  await page.goto('/diary')

  // Nothing is written before the person agrees; the diary hears of it through Kafka.
  await expect(button('Agree and start')).toBeVisible()
  await expect(link('Add to Lunch')).toHaveCount(0)
  await button('Agree and start').click()
  await link('Add to Lunch').click({ timeout: 60_000 })

  await search.fill(food)
  await button('Add it as a food of your own').click()
  await expect(page.getByLabel('Name', { exact: true })).toHaveValue(food)
  await page.getByLabel('Energy (kcal)').fill('116')
  await page.getByLabel('Protein (g)').fill('9')
  await button('Save').click()
  await page.getByLabel('Amount', { exact: true }).fill('200')
  await button('Add to diary').click()
  await expect(page.getByText('200 g')).toBeVisible()

  await link('Add to Dinner').click()
  await search.fill(food.toLowerCase())
  await page.getByRole('list', { name: 'Foods found' }).getByRole('button').first().click()
  await page.getByLabel('Amount', { exact: true }).fill('50')
  await button('Add to diary').click()
  await expect(page.getByText('50 g')).toBeVisible()

  await link('Targets').click()
  for (const [name, amount] of [
    ['Energy (kcal)', '2,000'],
    ['Protein (g)', '100'],
    ['Carbohydrate (g)', '250'],
    ['Fat (g)', '67'],
  ] as const) {
    await page.getByLabel(name).fill(amount)
  }
  await button('Save target').click()
  await expect(page.getByText('Saved.')).toBeVisible()
  await link('Diary').click()
  // 116 kcal and 9 g of protein in 100 g, 250 g eaten.
  await expect(page.getByText(/290 kcal of 2,000 kcal/)).toBeVisible()
  await expect(page.getByText('22.5 g of 100 g')).toBeVisible()

  // The query service follows the diary's events.
  await expect(async () => {
    await page.goto('/trends')
    await expect(page.getByText('1 day with entries')).toBeVisible({ timeout: 5_000 })
    await expect(page.getByText('290 kcal', { exact: true }).first()).toBeVisible({
      timeout: 1_000,
    })
    await page.getByText('Show as a table').click()
    const today = page.getByRole('table').getByRole('row').last()
    await expect(today).toContainText('290 kcal', { timeout: 1_000 })
    await expect(today).toContainText('2,000 kcal', { timeout: 1_000 })
  }).toPass({ timeout: 60_000 })
})

// Phase 6 exit gate: guesses of a model become entries only when the person says so.
test('a person asks about a photo, corrects the answer and logs it', async ({ page }) => {
  test.setTimeout(240_000)
  const lentils = `Lentils ${crypto.randomUUID().slice(0, 8)}`
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const weight = (name: string) => page.getByLabel(`Weight of ${name} (g)`)
  const photo = async () => {
    const drawn = await page.evaluate(() => {
      const canvas = document.createElement('canvas')
      canvas.width = 1600
      canvas.height = 1200
      canvas.getContext('2d')?.fillRect(200, 200, 900, 700)
      return canvas.toDataURL('image/png').split(',')[1] ?? ''
    })
    const buffer = Buffer.from(drawn, 'base64')
    await page.getByLabel('Choose a photo').setInputFiles({
      name: 'lunch.png',
      mimeType: 'image/png',
      buffer,
    })
  }

  await page.goto('/diary')
  await button('Sign in').click()
  await page.getByRole('textbox', { name: 'Email' }).fill(ana.email)
  await page.getByRole('textbox', { name: 'Password' }).fill(ana.password)
  await button('Sign In').click()
  await page.getByRole('link', { name: 'Add to Snack' }).click({ timeout: 60_000 })
  await button('Photo or words').click()
  await expect(page.getByText('30 questions left today.')).toBeVisible()
  await photo()

  // The catalog of this cluster has no lentils, so the person adds their own.
  await expect(weight('Lentils')).toHaveValue('250', { timeout: 60_000 })
  await button('Choose another food for Lentils').click()
  await page.getByLabel('Search by name or barcode').fill(lentils)
  await button('Add it as a food of your own').click()
  await page.getByLabel('Energy (kcal)').fill('100')
  await button('Save').click()
  await button('Leave out Bread').click()
  await weight('Lentils').fill('210')
  await button('Add 1 food to diary').click()
  await expect(page.getByText('210 g')).toBeVisible()

  // The same photo is answered at once and does not count; a sentence corrects it and does.
  await page.getByRole('link', { name: 'Add to Snack' }).click()
  await button('Photo or words').click()
  await expect(page.getByText('29 questions left today.')).toBeVisible()
  await photo()
  await expect(weight('Bread')).toBeVisible({ timeout: 60_000 })
  await page.getByLabel('Something wrong? Say it').fill(`180 g ${lentils}, no lentils, no bread`)
  await button('Correct').click()
  await expect(weight(lentils)).toHaveValue('180', { timeout: 60_000 })
  await button('Add 1 food to diary').click()
  await expect(page.getByText('180 g')).toBeVisible()
  await page.getByRole('link', { name: 'Add to Snack' }).click()
  await button('Photo or words').click()
  await expect(page.getByText('28 questions left today.')).toBeVisible()
  leaveBehind(ana)
})
