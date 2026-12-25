import { expect, test } from '@playwright/test'

const pages = [
  '/diary',
  '/recipes',
  '/targets',
  '/trends',
  '/timetable',
  '/planning/setup',
  '/shop',
  '/training',
  '/messages',
  '/members',
  '/notifications',
  '/calendar',
  '/appointments',
  '/integrations',
  '/items',
  '/training/records',
]

// What somebody with only a phone does: start page, sign in, look around, read a mail.
test('the demo account signs in from a phone and finds its centre', async ({ page, baseURL }) => {
  const strangers = new Set<string>()
  page.on('request', (request) => {
    const { origin, protocol } = new URL(request.url())
    if (protocol.startsWith('http') && origin !== baseURL) strangers.add(origin)
  })

  await page.goto('/start')
  await expect(page.getByRole('heading', { name: 'Vivara is ready' })).toBeVisible()
  const password = await page.locator('code').nth(1).innerText()
  await page.getByRole('link', { name: 'Open Vivara' }).click()

  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByLabel('Email').fill('demo@vivara.localhost')
  await page.getByRole('textbox', { name: 'Password' }).fill(password)
  await page.getByRole('button', { name: 'Sign In' }).click()

  // The first visit asks for consent, later ones do not.
  const terms = page.getByRole('checkbox', { name: /Terms of use/ })
  const hello = page.getByRole('heading', { name: 'Hello, Demo' })
  await expect(terms.or(hello)).toBeVisible()
  if (await terms.isVisible()) {
    await terms.check()
    await page.getByRole('checkbox', { name: /Privacy policy/ }).check()
    await page.getByRole('button', { name: 'Continue' }).click()
  }
  await expect(hello).toBeVisible()

  // Each reload asks Keycloak again in a hidden frame, which works only on the same address.
  for (const path of pages) {
    const failed: string[] = []
    const listen = (response: { status(): number; url(): string }) => {
      if (response.status() >= 500 || response.status() === 401)
        failed.push(`${response.status()} ${response.url()}`)
    }
    page.on('response', listen)
    await page.goto(path)
    await expect(page.getByRole('main').getByRole('heading').first(), path).toBeVisible()
    await page.waitForLoadState('load')
    page.off('response', listen)
    expect(failed, path).toEqual([])
  }
  expect([...strangers], 'every request stays on the one address').toEqual([])
})

// The mailbox forgets during a pause, so this one asks for a mail of its own.
test('a mail arrives and leads back to the one address', async ({ page, baseURL }) => {
  await page.goto('/')
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('link', { name: 'Forgot Password?' }).click()
  await page.getByLabel('Email').fill('demo@vivara.localhost')
  await page.getByRole('button', { name: 'Submit' }).click()

  await page.goto('https://demo-8025.app.github.test/')
  await page.getByText('Reset password').first().click()
  // On a phone the open mail hides the list, which names the address as well.
  const receiver = page.getByText('demo@vivara.localhost').filter({ visible: true })
  await expect(receiver.first()).toBeVisible()
  const newest = await page.goto('https://demo-8025.app.github.test/api/v1/message/latest')
  expect(((await newest?.json()) as { Text: string }).Text).toContain(
    `${baseURL}/realms/vivara/login-actions/`,
  )
})
