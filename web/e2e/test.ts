import AxeBuilder from '@axe-core/playwright'
import { test as base, type Page } from '@playwright/test'
import { fakeApi, fakeKeycloak, fakeTenancy, NORTH, type Sent, type Tenancy } from './fakes'

/** The app against played services; a test changes `tenancy` before it opens a page. */
export const test = base.extend<{ sent: Sent; tenancy: Tenancy }>({
  // eslint-disable-next-line no-empty-pattern
  tenancy: async ({}, use) => {
    await use({ active: NORTH, agreed: true })
  },
  sent: [
    async ({ page, tenancy }, use) => {
      const sent: Sent = { traceparents: [], tokenRequests: [], spans: [] }
      await fakeKeycloak(page, sent, tenancy)
      await fakeKeycloak(page, sent, tenancy, 'vivara-root')
      await fakeTenancy(page, tenancy)
      await fakeApi(page, sent, ['Yoga mat', 'Foam roller', 'Kettlebell 12 kg'])
      await use(sent)
    },
    { auto: true },
  ],
})

export async function violations(page: Page, part = 'html') {
  // Halfway through a transition a text has a colour that nobody gets to read.
  await page.waitForFunction(() =>
    document.getAnimations().every(({ effect, playState }) => {
      const endless = effect?.getComputedTiming().endTime === Infinity
      return endless || playState !== 'running'
    }),
  )
  return (await new AxeBuilder({ page }).include(part).analyze()).violations
}

export async function signIn(page: Page) {
  await page.getByRole('button', { name: /^(Sign in|Iniciar sesión)$/ }).click()
  await page.getByRole('link', { name: 'Log in as demo' }).click()
}

/** Nothing may be wider than the screen. */
export const overflow = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

/** A day as the browser of these tests counts them; where they run it can be another one already. */
export const dayAgo = (days: number) =>
  new Date(Date.now() - days * 86_400_000).toLocaleDateString('sv', { timeZone: 'Europe/Madrid' })
