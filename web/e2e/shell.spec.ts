import AxeBuilder from '@axe-core/playwright'
import { expect, test as base, type Page } from '@playwright/test'
import { fakeApi, fakeKeycloak, type Sent } from './fakes'

const test = base.extend<{ sent: Sent }>({
  sent: async ({ page }, use) => {
    const sent: Sent = { traceparents: [], tokenRequests: [], spans: [] }
    await fakeKeycloak(page, sent)
    await fakeApi(page, sent, ['Yoga mat', 'Foam roller', 'Kettlebell 12 kg'])
    await use(sent)
  },
})

const violations = async (page: Page, part = 'html') =>
  (await new AxeBuilder({ page }).include(part).analyze()).violations

async function signIn(page: Page) {
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('link', { name: 'Log in as demo' }).click()
}

test('signs in with PKCE, returns to the page and keeps the token out of storage', async ({
  page,
  sent,
}) => {
  await page.goto('/items')
  await signIn(page)
  await expect(page.getByRole('cell', { name: 'Yoga mat' })).toBeVisible()

  expect(new URL(page.url()).pathname + new URL(page.url()).search).toBe('/items')
  expect(sent.tokenRequests[0]).toContain('code_verifier=')
  const stored = await page.evaluate(() => JSON.stringify([localStorage, sessionStorage]))
  expect(stored).not.toContain('access-token-of-demo')

  // A reload loses the token and gets a new one from the running session.
  await page.reload()
  await expect(page.getByRole('cell', { name: 'Yoga mat' })).toBeVisible()
  expect(sent.tokenRequests).toHaveLength(2)
})

test('registers an item with the keyboard, and the browser span joins the trace', async ({
  page,
  sent,
}) => {
  await page.goto('/items')
  await signIn(page)
  await page.getByRole('cell', { name: 'Yoga mat' }).waitFor()

  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Skip to content' })).toBeFocused()
  await page.keyboard.press('Enter')
  await page.keyboard.press('Tab')
  await expect(page.getByLabel('Name')).toBeFocused()
  await page.keyboard.type('Balance board')
  const posted = page.waitForRequest(
    (request) => request.method() === 'POST' && request.url().includes('/items'),
  )
  await page.keyboard.press('Enter')
  await expect(page.getByRole('cell', { name: 'Balance board' })).toBeVisible()

  const [, trace, span] = (await (await posted).headerValue('traceparent'))?.split('-') ?? []
  await expect.poll(() => sent.spans.map(({ body }) => body).join()).toContain(trace)
  const exported = sent.spans.find(({ body }) => trace && body.includes(trace))
  expect(exported?.body).toContain(span)
  expect(exported?.body).toContain('POST /v1/items')
  expect(exported?.authorization).toBe('Bearer access-token-of-demo')
})

for (const scheme of ['light', 'dark'] as const) {
  test(`has no accessibility violations (${scheme})`, async ({ page, sent }) => {
    expect(sent.spans).toHaveLength(0)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    await page.goto('/')
    await page.getByRole('button', { name: 'Sign in' }).waitFor()
    expect(await violations(page)).toEqual([])

    await signIn(page)
    await page.getByRole('heading', { name: 'Hello, Demo' }).waitFor()
    expect(await violations(page)).toEqual([])

    await page.getByRole('link', { name: 'Open items' }).click()
    await page.getByRole('cell', { name: 'Yoga mat' }).waitFor()
    await page.getByRole('button', { name: 'Register' }).click()
    await page.getByText('Enter a name.').waitFor()
    expect(await violations(page)).toEqual([])
  })
}

test('has no accessibility violations with a menu open, in Spanish and on an unknown page', async ({
  page,
  sent,
  isMobile,
}) => {
  await page.emulateMedia({ reducedMotion: 'reduce' })
  await page.goto('/nowhere')
  await signIn(page)
  await page.getByRole('link', { name: 'Back to home' }).waitFor()
  expect(await violations(page)).toEqual([])
  await page.getByRole('link', { name: 'Back to home' }).click()

  for (const name of ['Language', 'Theme', /^Account of/]) {
    await page.getByRole('button', { name }).click()
    await page.getByRole('menu').waitFor()
    // The page behind an open menu is hidden from assistive technology.
    expect(await violations(page, '[role=menu]')).toEqual([])
    await page.keyboard.press('Escape')
    await expect(page.getByRole('menu')).toHaveCount(0)
  }
  if (isMobile) {
    await page.getByRole('button', { name: 'Open menu' }).click()
    await page.getByRole('dialog').waitFor()
    expect(await violations(page, '[role=dialog]')).toEqual([])
    await page.keyboard.press('Escape')
  }

  await page.getByRole('button', { name: 'Language' }).click()
  await page.getByRole('menuitemradio', { name: 'Español' }).click()
  await page.getByRole('heading', { name: /^Hola/ }).waitFor()
  expect(await violations(page)).toEqual([])
  expect(sent.traceparents).toEqual([])
})

test('signing in, menus and navigation work with the keyboard', async ({
  page,
  sent,
  isMobile,
}) => {
  await page.goto('/')
  await page.getByRole('button', { name: 'Sign in' }).waitFor()
  const press = async (name: string, role: 'button' | 'link' = 'button') => {
    const target = page.getByRole(role, { name, exact: true })
    for (let i = 0; i < 20; i++) {
      if (await target.evaluate((element) => element === document.activeElement)) break
      await page.keyboard.press('Tab')
    }
    await expect(target).toBeFocused()
    await page.keyboard.press('Enter')
  }
  await press('Sign in')
  await page.getByRole('link', { name: 'Log in as demo' }).press('Enter')
  await page.getByRole('heading', { name: 'Hello, Demo' }).waitFor()

  await press('Theme')
  await page.keyboard.press('ArrowDown')
  await page.keyboard.press('Escape')
  await expect(page.getByRole('button', { name: 'Theme' })).toBeFocused()

  await page.evaluate(() => {
    if (document.activeElement instanceof HTMLElement) document.activeElement.blur()
  })
  if (isMobile) await press('Open menu')
  await press('Items', 'link')
  await expect(page.getByRole('cell', { name: 'Yoga mat' })).toBeVisible()
  expect(sent.tokenRequests).toHaveLength(1)
})

test('shows times in the zone and the language of the browser', async ({ page, sent }) => {
  await page.goto('/items')
  await signIn(page)
  const row = page.getByRole('row', { name: /Yoga mat/ })
  await expect(row).toContainText('21 Dec 2026, 10:30')
  await page.getByRole('button', { name: 'Language' }).click()
  await page.getByRole('menuitemradio', { name: 'Español' }).click()
  await expect(row).toContainText('21 dic 2026, 10:30')
  expect(sent.traceparents).not.toHaveLength(0)
})

test('fits the screen and offers the menu', async ({ page, sent, isMobile }) => {
  await page.goto('/')
  await signIn(page)
  if (isMobile) await page.getByRole('button', { name: 'Open menu' }).click()
  await page.getByRole('link', { name: 'Items', exact: true }).click()
  await page.getByRole('cell', { name: 'Yoga mat' }).waitFor()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  )
  expect(overflow).toBe(0)
  expect(sent.traceparents.every((value) => /^00-[0-9a-f]{32}-[0-9a-f]{16}-01$/.test(value))).toBe(
    true,
  )
})
