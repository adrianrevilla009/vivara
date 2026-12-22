import { writeFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { agree } from './people'

const { DEMO_PASSWORD = '', TRACE_FILE = '' } = process.env

test('a person signs in through Keycloak and registers an item', async ({ page }) => {
  const refused: string[] = []
  page.on('console', (message) => {
    if (message.text().includes('Content Security Policy')) refused.push(message.text())
  })
  await page.goto('/items')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('textbox', { name: 'Email' }).fill('demo')
  await page.getByRole('textbox', { name: 'Password' }).fill(DEMO_PASSWORD)
  await page.getByRole('button', { name: 'Sign In' }).click()
  await agree(page)
  await expect(page.getByRole('heading', { name: 'Items', level: 1 })).toBeVisible()

  const name = `Browser ${crypto.randomUUID()}`
  const posted = page.waitForRequest(
    (request) => request.method() === 'POST' && request.url().endsWith('/v1/items'),
  )
  const exported = posted.then(async (request) => {
    const trace = (await request.headerValue('traceparent'))?.split('-')[1]
    await page.waitForResponse(
      (response) =>
        response.url().endsWith('/otlp/v1/traces') &&
        response.ok() &&
        !!trace &&
        !!response.request().postData()?.includes(trace),
    )
    return trace
  })
  await page.getByLabel('Name').fill(name)
  await page.getByRole('button', { name: 'Register' }).click()
  await expect(page.getByRole('cell', { name })).toBeVisible()
  const trace = (await exported) ?? ''

  // The token is gone after a reload; the running Keycloak session gives a new one.
  await page.reload()
  await expect(page.getByRole('cell', { name })).toBeVisible()

  await page.getByRole('button', { name: /^Account of/ }).click()
  await page.getByRole('menuitem', { name: 'Sign out' }).click()
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  // The Keycloak session has ended too: nothing signs the person in again.
  await page.goto('/items')
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  await expect(page.getByRole('cell', { name })).toHaveCount(0)

  expect(refused).toEqual([])
  writeFileSync(TRACE_FILE, trace)
})
