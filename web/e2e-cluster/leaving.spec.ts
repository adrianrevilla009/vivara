import { readFile, writeFile } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import { claimsOf, tokenOf } from './people'

const {
  LEAVER_EMAIL: email = '',
  LEAVER_PASSWORD: password = '',
  LEAVER_FILE = '',
  SERVICES = '',
} = process.env

async function signIn(page: Page) {
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await page.getByRole('textbox', { name: 'Email' }).fill(email)
  await page.getByRole('textbox', { name: 'Password' }).fill(password)
  await page.getByRole('button', { name: 'Sign In', exact: true }).click()
}

// Phase 9 exit gate: export and erasure, in every service that holds something about somebody.
test('somebody takes their data along and leaves', async ({ page }) => {
  test.setTimeout(300_000)
  await page.goto('/your-data')
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Your data', exact: true })).toBeVisible()
  const { sub } = claimsOf(await tokenOf(page))

  await test.step('the file has something from every service', async () => {
    const download = page.waitForEvent('download')
    await page.getByRole('button', { name: 'Download' }).click()
    const text = await readFile(await (await download).path(), 'utf8')
    const { parts } = JSON.parse(text) as { parts: Record<string, Record<string, unknown[]>> }
    for (const service of SERVICES.split(' ')) {
      const rows = Object.values(parts[service] ?? {}).flat()
      expect(rows.length, `rows of ${service}`).toBeGreaterThan(0)
    }
    expect(text).toContain(email)
  })

  await test.step('the account is deleted after typing the word', async () => {
    await page.getByLabel('Type DELETE to confirm').fill('DELETE')
    await page.getByRole('button', { name: 'Delete my account' }).click()
    await expect(page.getByRole('heading', { name: 'Your account is deleted' })).toBeVisible()
    await writeFile(LEAVER_FILE, sub as string)
  })

  await test.step('nobody can sign in to it any more', async () => {
    await page.context().clearCookies()
    await expect(async () => {
      await page.goto('/')
      await signIn(page)
      await expect(page.getByText(/Invalid username or password/)).toBeVisible({ timeout: 5_000 })
    }).toPass({ timeout: 120_000 })
  })
})
