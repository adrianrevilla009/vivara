import { execFileSync } from 'node:child_process'
import { expect, test, type Page } from '@playwright/test'
import { dayTimeZone, invite, join, leaveBehind, mailAbout, mailsAbout, openTenant } from './people'

const { PERSON_PASSWORD: password = '' } = process.env

const kubectl = (...args: string[]) =>
  execFileSync('kubectl', ['--context', 'k3d-vivara', '-n', 'vivara-chat', ...args])

async function write(page: Page, text: string) {
  const field = page.getByLabel('Your message')
  await field.fill(text)
  await field.press('Enter')
}

const texts = (page: Page) => page.getByRole('log').getByRole('article').locator('p:nth-child(2)')

/** Both see the same, each message once and in the same order. */
async function bothSee(pages: Page[], ...expected: string[]) {
  for (const page of pages) {
    await expect(page.getByRole('log').getByText('Sending…')).toHaveCount(0, { timeout: 150_000 })
    await expect(texts(page)).toHaveCount(expected.length, { timeout: 60_000 })
  }
  const [first, ...others] = await Promise.all(pages.map((page) => texts(page).allTextContents()))
  expect([...(first ?? [])].sort()).toEqual([...expected].sort())
  for (const other of others) expect(other).toEqual(first)
}

// Phase 7 exit gate: the chat survives reconnects.
test('two people write to each other', async ({ browser }) => {
  test.setTimeout(900_000)
  const run = crypto.randomUUID().slice(0, 8)
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${run}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Centro ${run}`, ana.email)
  const coach = await join(await browser.newContext(), ana)
  await invite(coach, leo.email)
  const client = await join(await browser.newContext({ timezoneId: dayTimeZone() }), leo)
  const both = [coach, client]

  await test.step('a client writes to the team, and the answer comes without a reload', async () => {
    await coach.goto('/messages')
    await expect(coach.getByText('You have no conversations yet.')).toBeVisible()
    await client.goto('/messages/new')
    await client.getByRole('button', { name: 'Write to Ana Prueba' }).click()
    await write(client, 'Hello')
    const row = coach.getByRole('link', { name: /Leo Prueba.*1 unread/ })
    await expect(row).toBeVisible({ timeout: 10_000 })
    await row.click()
    await write(coach, 'Hi Leo')
    await expect(client.getByRole('log').getByText('Hi Leo')).toBeVisible({ timeout: 10_000 })
    await expect(coach.getByRole('log').getByText('Read', { exact: true })).toBeVisible()
    await bothSee(both, 'Hello', 'Hi Leo')
  })

  await test.step('what is written without a connection arrives once it is back', async () => {
    await client.context().setOffline(true)
    await write(client, 'From the train')
    await write(coach, 'Are you there?')
    await expect(client.getByRole('log').getByText('Sending…')).toBeVisible()
    await expect(client.getByRole('log').getByText('Are you there?')).toHaveCount(0)
    await client.context().setOffline(false)
    await bothSee(both, 'Hello', 'Hi Leo', 'From the train', 'Are you there?')
  })

  await test.step('nothing is lost or doubled when the service goes away', async () => {
    kubectl('delete', 'pods', '-l', 'app.kubernetes.io/name=chat', '--grace-period=1')
    await write(client, 'One')
    await write(coach, 'Two')
    await write(client, 'Three')
    // It takes the new pod longer than this to start, so all of it was written into a gap.
    for (const page of both) {
      await expect(page.getByRole('log').getByText('Sending…').first()).toBeVisible()
    }
    await bothSee(
      both,
      'Hello',
      'Hi Leo',
      'From the train',
      'Are you there?',
      'One',
      'Two',
      'Three',
    )
    // And both hear of news again by themselves.
    await write(coach, 'Four')
    await expect(client.getByRole('log').getByText('Four')).toBeVisible({ timeout: 45_000 })
    // At once, not when the page looks again after a minute.
    await write(client, 'Five')
    await expect(coach.getByRole('log').getByText('Five')).toBeVisible({ timeout: 10_000 })
    await write(coach, 'Six')
    await expect(client.getByRole('log').getByText('Six')).toBeVisible({ timeout: 10_000 })
  })

  await test.step('a hidden message loses its text on the open page', async () => {
    const message = coach.getByRole('article').filter({ hasText: 'Three' })
    await message.getByRole('button', { name: 'Report the message of Leo Prueba' }).click()
    await message.getByLabel('What is wrong with it?').fill('Not for me')
    await message.getByRole('button', { name: 'Send the report' }).click()
    await expect(message.getByText('The administrators will look at it.')).toBeVisible()
    await coach.goto('/messages/reports')
    await expect(coach.getByText('Not for me')).toBeVisible()
    await coach.getByRole('button', { name: 'Hide the message of Leo Prueba' }).click()
    await expect(coach.getByText('Nothing waits for a decision.')).toBeVisible()
    await expect(client.getByText('This message was hidden by the centre.')).toBeVisible()
    await expect(client.getByRole('log').getByText('Three')).toHaveCount(0)
  })

  await test.step('who is not there gets one mail, without what was written', async () => {
    const address = new URL(client.url()).pathname
    const subject = 'You have a message'
    const before = await mailsAbout(coach.request, leo.email, subject)
    await client.goto('about:blank')
    await coach.goto(address)
    await write(coach, 'A secret plan')
    await expect
      .poll(() => mailsAbout(coach.request, leo.email, subject), { timeout: 180_000 })
      .toBe(before + 1)
    const mail = await mailAbout(coach.request, leo.email, subject)
    expect(mail).not.toContain('secret')
    expect(mail).toContain('/messages')
    // He has not read it, so more of it is no news. Mails leave after a minute.
    await write(coach, 'Another plan')
    await coach.waitForTimeout(90_000)
    expect(await mailsAbout(coach.request, leo.email, subject)).toBe(before + 1)
  })
  leaveBehind(leo)
})
