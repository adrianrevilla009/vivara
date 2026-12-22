import { expect, test } from '@playwright/test'
import { agree } from './people'

// Phase 3 exit gate: from the consent to the trends, through all services.
test('a person logs what they eat and sees it in the trends', async ({ page }) => {
  test.setTimeout(240_000)
  const food = `Lentejas ${crypto.randomUUID().slice(0, 8)}`
  const link = (name: string) => page.getByRole('link', { name, exact: true })
  const button = (name: string) => page.getByRole('button', { name, exact: true })
  const search = page.getByLabel('Search by name or barcode')

  await page.goto('/diary')
  await button('Sign in').click()
  await page.getByRole('textbox', { name: 'Email' }).fill('demo')
  await page.getByRole('textbox', { name: 'Password' }).fill(process.env.DEMO_PASSWORD ?? '')
  await button('Sign In').click()
  await agree(page)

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
