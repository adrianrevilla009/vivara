import { readFileSync, writeFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { invite, join, leaveBehind, linkFor, openTenant } from './people'

const { PERSON_PASSWORD: password = '', RECOVERY_FILE: file = '' } = process.env

async function write(page: Page, text: string) {
  await page.getByLabel('Your message').fill(text)
  await page.getByLabel('Your message').press('Enter')
  const log = page.getByRole('log')
  await expect(log.getByText(text)).toBeVisible()
  await expect(log.getByText('Sending…')).toHaveCount(0)
}

async function signIn(page: Page, email: string) {
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await page.getByRole('textbox', { name: 'Email' }).fill(email)
  await page.getByRole('textbox', { name: 'Password' }).fill(password)
  await page.getByRole('button', { name: 'Sign In', exact: true }).click()
}

const known = () => JSON.parse(readFileSync(file, 'utf8')) as { ana: string; address: string }

// The three parts of tests/e2e/recovery.sh in which somebody uses the app.
test('before: a centre fills with life', async ({ browser }) => {
  test.setTimeout(300_000)
  const run = crypto.randomUUID().slice(0, 8)
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${run}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Centro ${run}`, ana.email)
  const coach = await join(await browser.newContext(), ana)
  // Clients can write to staff who have opened their messages.
  await coach.goto('/messages')
  await expect(coach.getByText('You have no conversations yet.')).toBeVisible()
  await invite(coach, leo.email)
  const client = await join(await browser.newContext(), leo)
  // The chat hears of the new people a moment later.
  await expect(async () => {
    await client.goto('/messages/new')
    await client.getByRole('button', { name: 'Write to Ana Prueba' }).click({ timeout: 5_000 })
  }).toPass({ timeout: 120_000 })
  await write(client, 'Written in time')
  await expect(client).toHaveURL(/\/messages\/[0-9a-f-]{36}$/)
  writeFileSync(file, JSON.stringify({ ana: ana.email, address: new URL(client.url()).pathname }))
  leaveBehind(leo)
})

test('too late: somebody writes after the moment that comes back', async ({ page }) => {
  const { ana, address } = known()
  await page.goto(address)
  await signIn(page, ana)
  await write(page, 'Written too late')
})

test('after: life goes on from that moment', async ({ page }) => {
  test.setTimeout(300_000)
  const { ana, address } = known()
  await expect(async () => {
    await page.goto(address)
    await signIn(page, ana)
    await expect(page.getByLabel('Your message')).toBeVisible({ timeout: 10_000 })
  }).toPass({ timeout: 120_000 })
  await expect(page.getByRole('log').getByText('Written too late')).toHaveCount(0)
  await write(page, 'Written afterwards')
  // Events flow again, through the outbox, Kafka and the mails: somebody new is invited.
  const next = `mia-${crypto.randomUUID().slice(0, 8)}@example.com`
  await invite(page, next)
  await linkFor(page.request, next, /https:\/\/app\.\S+\/join#\S+/)
})
