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

export const violations = async (page: Page, part = 'html') =>
  (await new AxeBuilder({ page }).include(part).analyze()).violations

export async function signIn(page: Page) {
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('link', { name: 'Log in as demo' }).click()
}

/** Nothing may be wider than the screen. */
export const overflow = (page: Page) =>
  page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
