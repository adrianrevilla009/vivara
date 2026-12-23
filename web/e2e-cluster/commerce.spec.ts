import { execFileSync } from 'node:child_process'
import { expect, test, type Page } from '@playwright/test'
import { plan, setUp } from './classes'
import { invite, join, openTenant } from './people'

const { PERSON_PASSWORD: password = '' } = process.env

/** Tells the stand-in for Stripe to do something that no page of it offers. */
const stripe = (control: string) =>
  execFileSync('kubectl', [
    ...['--context', 'k3d-vivara', '-n', 'vivara-stripe', 'exec', 'deploy/stripe-fake', '--'],
    ...[
      'node',
      '-e',
      'fetch(process.argv[1], { method: "POST" }).then((it) => it.ok || process.exit(1))',
    ],
    `http://localhost:8080/_test/${control}`,
  ])

const credits = (page: Page) => page.getByRole('status').filter({ hasText: /^\d+ credits?$/ })

async function buyPack(client: Page) {
  await client.goto('/shop')
  await client.getByRole('button', { name: 'Buy Ten' }).click()
  await client.waitForURL(/pay\.vivara\.localhost\/pay\//)
}

// Phase 5 exit gate: paying, booking with credits, repeated and lost webhooks, paying back.
test('a centre is paid, and credits pay for a class', async ({ browser }) => {
  test.setTimeout(400_000)
  const run = crypto.randomUUID().slice(0, 8)
  const yoga = `Yoga ${run}`
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${run}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Centro ${run}`, ana.email)
  const admin = await join(await browser.newContext(), ana)
  await invite(admin, leo.email)
  const client = await join(await browser.newContext(), leo)

  await test.step('the centre opens its account and sells a pack', async () => {
    await admin.goto('/billing')
    await admin.getByRole('button', { name: 'Open an account' }).click()
    await admin.getByRole('button', { name: 'Complete' }).click()
    await expect(admin.getByText('Your centre can take payments.')).toBeVisible()
    const product = admin.getByRole('form', { name: 'New product' })
    await product.getByLabel('Name of the product').fill('Ten')
    await product.getByLabel('Price in euros').fill('80')
    await product.getByRole('button', { name: 'Add' }).click()
    await expect(product.getByText('Saved.')).toBeVisible()
  })

  await test.step('it chooses a plan, which raises its limits', async () => {
    await admin.getByRole('button', { name: 'Choose Growth' }).click()
    await admin.getByRole('alertdialog').getByRole('button', { name: 'Choose' }).click()
    await admin.getByRole('button', { name: 'Pay' }).click()
    await expect(admin.getByText('Your centre is on Growth.')).toBeVisible()
    await expect(async () => {
      await admin.goto('/members')
      await expect(admin.getByText(/^1 of 20$/).first()).toBeVisible({ timeout: 3000 })
    }).toPass({ timeout: 60_000 })
  })

  const start = new Date(Date.now() + 48 * 3_600_000)
  const here = new Intl.DateTimeFormat('sv').format(start)
  await setUp(admin, yoga, 2)
  await plan(admin, start)

  await test.step('without credits there is no place', async () => {
    await client.goto(`/timetable/${here}`)
    await client.getByRole('button', { name: `Book ${yoga}` }).click()
    await expect(client.getByText(/^Your credits were not enough/)).toBeVisible()
  })

  await test.step('credits are bought and pay for the place', async () => {
    await buyPack(client)
    await client.getByRole('button', { name: 'Pay' }).click()
    await expect(credits(client)).toHaveText('10 credits')
    await client.goto(`/timetable/${here}`)
    await client.getByRole('button', { name: `Book ${yoga}` }).click()
    await expect(client.getByText(/Your code: /)).toBeVisible()
    await client.goto('/shop')
    await expect(credits(client)).toHaveText('8 credits')
  })

  await test.step('they come back with the cancellation', async () => {
    await client.goto(`/timetable/${here}`)
    await client.getByRole('button', { name: `Cancel booking of ${yoga}` }).click()
    await client.getByRole('alertdialog').getByRole('button', { name: 'Cancel booking' }).click()
    await expect(async () => {
      await client.goto('/shop')
      await expect(credits(client)).toHaveText('10 credits', { timeout: 3000 })
    }).toPass({ timeout: 60_000 })
  })

  await test.step('every webhook comes again and changes nothing', async () => {
    stripe('replay')
    await client.waitForTimeout(10_000)
    await client.reload()
    await expect(credits(client)).toHaveText('10 credits')
  })

  await test.step('a payment whose webhook was lost is found by the comparison', async () => {
    await buyPack(client)
    stripe(`pay-silently/${new URL(client.url()).pathname.split('/').at(-1) ?? ''}`)
    await client.goto('/shop')
    await expect(credits(client)).toHaveText('10 credits')
    await admin.goto('/billing')
    await admin.getByRole('button', { name: 'Compare' }).click()
    await expect(admin.getByText(/1 was missing here/)).toBeVisible()
    await expect(admin.getByText('Everything agrees.')).toBeVisible()
    await client.reload()
    await expect(credits(client)).toHaveText('20 credits')
  })

  await test.step('a purchase is paid back, and its credits go', async () => {
    await admin.reload()
    await admin
      .getByRole('button', { name: /^Pay back Ten/ })
      .first()
      .click()
    await admin.getByRole('alertdialog').getByRole('button', { name: 'Pay back' }).click()
    await expect(admin.getByText(/Paid back/)).toBeVisible()
    await client.reload()
    await expect(credits(client)).toHaveText('10 credits')
    await admin.getByRole('button', { name: 'Compare' }).click()
    await expect(admin.getByText('Everything agrees.')).toBeVisible()
  })
})
