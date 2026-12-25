import { readFile } from 'node:fs/promises'
import { expect } from '@playwright/test'
import { SOUTH } from './fakes'
import { overflow, signIn, test, violations } from './test'

test('an invitation is accepted after the login and leads into its tenant', async ({
  page,
  tenancy,
}) => {
  tenancy.active = undefined
  tenancy.agreed = false
  await page.goto('/join#one-time-secret')
  await signIn(page)

  await page.getByRole('heading', { name: 'Before you start' }).waitFor()
  expect(await violations(page)).toEqual([])
  expect(await overflow(page)).toBe(0)
  await page.getByRole('checkbox', { name: /Terms of use/ }).press('Space')
  await page.getByRole('checkbox', { name: /Privacy policy/ }).press('Space')
  await page.getByRole('button', { name: 'Continue' }).press('Enter')

  const accept = page.getByRole('button', { name: 'Accept invitation' })
  await accept.waitFor()
  expect(await violations(page)).toEqual([])
  await expect(page).toHaveURL(/\/join$/)
  await accept.press('Enter')
  await expect(page.getByRole('heading', { name: 'Hello, Demo' })).toBeVisible()
  await expect(page.getByRole('button', { name: /Clínica Sur/ })).toBeVisible()
  expect(tenancy.active).toBe(SOUTH)
})

test('somebody in several tenants chooses one, and changes it in the header', async ({
  page,
  tenancy,
}) => {
  tenancy.active = undefined
  await page.goto('/')
  await signIn(page)
  await page.getByRole('heading', { name: /Where do you want/ }).waitFor()
  expect(await violations(page)).toEqual([])
  await page.getByRole('button', { name: /Clínica Sur/ }).click()
  // Until the page changes, the button of the choice has the same name as the menu.
  await page.getByRole('heading', { name: 'Hello, Demo' }).waitFor()

  await page.getByRole('button', { name: /Clínica Sur/ }).press('Enter')
  await page.getByRole('menuitemradio', { name: /Gimnasio Norte/ }).waitFor()
  expect(await violations(page, '[role=menu]')).toEqual([])
  await page.keyboard.press('Home')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('button', { name: /Gimnasio Norte/ })).toBeVisible()
})

for (const colorScheme of ['light', 'dark'] as const) {
  test(`people, consents and the operator console are accessible and fit (${colorScheme})`, async ({
    page,
  }) => {
    await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' })
    await page.goto('/members')
    await signIn(page)
    await page.getByText('leo@example.com').waitFor()
    await page.getByText('2 of 5').first().waitFor()
    expect(await violations(page)).toEqual([])
    expect(await overflow(page)).toBe(0)

    await page.getByRole('button', { name: /^Remove Evangelina/ }).click()
    await page.getByRole('alertdialog').waitFor()
    expect(await violations(page, '[role=alertdialog]')).toEqual([])
    await page.keyboard.press('Escape')

    await page.getByRole('button', { name: /^Account of/ }).click()
    await page.getByRole('menuitem', { name: 'Privacy and consents' }).click()
    await page.getByRole('checkbox', { name: /News and offers/ }).waitFor()
    expect(await violations(page)).toEqual([])

    await page.getByRole('button', { name: /^Account of/ }).click()
    await page.getByRole('menuitem', { name: 'Your data' }).click()
    await page.getByRole('button', { name: 'Delete my account' }).click()
    await page.getByText('Type DELETE exactly like this.').waitFor()
    expect(await violations(page)).toEqual([])
    expect(await overflow(page)).toBe(0)

    // Another realm: the session of the app does not open the console.
    await page.goto('/root/')
    await page.getByRole('heading', { name: 'Sign in as an operator' }).waitFor()
    await signIn(page)
    await page.getByText('Gimnasio Norte').waitFor()
    await page.getByText('Invite the first administrator again').click()
    expect(await violations(page)).toEqual([])
    expect(await overflow(page)).toBe(0)
    await expect(page).toHaveURL(/\/root\/$/)
  })
}

test('what the services hold is downloaded as one file', async ({ page }) => {
  await page.route('**/api/*/v1/me/data', async (route) => {
    const service = new URL(route.request().url()).pathname.split('/')[2]
    await route.fulfill({ json: { service, sections: { rows: [{ service }] } } })
  })
  await page.goto('/your-data')
  await signIn(page)
  const download = page.waitForEvent('download')
  await page.getByRole('button', { name: 'Download' }).click()
  const file = await download
  expect(file.suggestedFilename()).toMatch(/^vivara-.*\.json$/)
  const text = await readFile(await file.path(), 'utf8')
  const { parts } = JSON.parse(text) as { parts: Record<string, unknown> }
  expect(Object.keys(parts)).toHaveLength(14)
})
