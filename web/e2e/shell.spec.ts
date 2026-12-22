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

const violations = async (page: Page) => (await new AxeBuilder({ page }).analyze()).violations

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
