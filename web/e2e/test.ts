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

/**
 * What keeps somebody from using the page: the findings of axe and, for a whole page, what does not fit at 400% zoom and
 * what cannot be reached or seen with the keyboard (WCAG 2.2: 1.4.10, 2.1.1, 2.4.7 and 2.4.11).
 */
export async function violations(page: Page, part = 'html') {
  // Halfway through a transition a text has a colour that nobody gets to read.
  await page.waitForFunction(() =>
    document.getAnimations().every(({ effect, playState }) => {
      const endless = effect?.getComputedTiming().endTime === Infinity
      return endless || playState !== 'running'
    }),
  )
  const found: unknown[] = (await new AxeBuilder({ page }).include(part).analyze()).violations
  if (part === 'html') found.push(...(await magnified(page)), ...(await byKeyboard(page)))
  return found
}

/** A window of 1280 by 1024 at 400% has room for 320 by 256. */
async function magnified(page: Page) {
  const size = page.viewportSize()
  if (!size) return []
  await page.setViewportSize({ width: 320, height: 256 })
  const wide = await page.evaluate(() => {
    const { clientWidth, scrollWidth } = document.documentElement
    if (scrollWidth <= clientWidth) return []
    return [...document.querySelectorAll('body *')]
      .filter((it) => it.getBoundingClientRect().right > clientWidth + 1)
      .map((it) => `too wide at 400%: ${it.outerHTML.slice(0, 120)}`)
      .slice(-3)
  })
  await page.setViewportSize(size)
  return wide
}

/** Walks through the page with the Tab key. */
async function byKeyboard(page: Page) {
  const expected = await page.evaluate(() => {
    const look = (it: Element) => {
      const { outlineStyle, outlineWidth, outlineColor, boxShadow, borderColor } =
        getComputedStyle(it)
      return [outlineStyle, outlineWidth, outlineColor, boxShadow, borderColor].join()
    }
    const still = document.createElement('style')
    still.textContent = '* { transition: none !important }'
    document.head.append(still)
    // The page may have given somebody the focus already.
    if (document.activeElement instanceof HTMLElement) document.activeElement.blur()
    const can = 'a[href], button, input, select, textarea, summary, audio[controls], [tabindex="0"]'
    const waiting = new Map<Element, string>()
    // A dialog keeps the focus inside.
    const inside =
      document.querySelector('[role=dialog], [role=alertdialog], [role=menu]') ?? document
    for (const it of inside.querySelectorAll<HTMLInputElement>(can)) {
      // Of a group of radio buttons the Tab key reaches one, and the arrows the others.
      const isOther = it.type === 'radio' && !it.checked
      const isOut =
        it.tabIndex < 0 || it.matches(':disabled') || it.closest('[inert], [aria-hidden=true]')
      if (!isOther && !isOut && it.checkVisibility({ visibilityProperty: true }))
        waiting.set(it, look(it))
    }
    const count = waiting.size
    const findings: string[] = []
    const name = (it: Element) => it.outerHTML.slice(0, 160)
    const step = () => {
      const it = document.activeElement
      const before = it && waiting.get(it)
      if (!it || before === undefined) return waiting.size
      waiting.delete(it)
      if (look(it) === before && !it.closest('label, :focus-within[data-focus]'))
        findings.push(`focus not visible: ${name(it)}`)
      const { left, top, width, height } = it.getBoundingClientRect()
      const [x, y] = [left + width / 2, top + height / 2]
      const over = width > 1 && height > 1 ? document.elementFromPoint(x, y) : it
      if (over && !it.contains(over) && !over.contains(it) && !over.closest('label'))
        findings.push(`covered while it has the focus: ${name(it)} by ${name(over)}`)
      return waiting.size
    }
    const end = () => {
      still.remove()
      return [...findings, ...[...waiting.keys()].map((it) => `not reached with Tab: ${name(it)}`)]
    }
    Object.assign(window, { walk: { step, end } })
    if (inside === document) {
      const start = document.createElement('span')
      start.tabIndex = -1
      document.body.prepend(start)
      start.focus()
      start.remove()
    }
    return count
  })
  interface Walk {
    walk: { step: () => number; end: () => string[] }
  }
  // The parts of a date are stops of their own.
  for (let left = expected, presses = 0; left > 0 && presses < expected * 4 + 5; presses++) {
    await page.keyboard.press('Tab')
    left = await page.evaluate(() => (window as unknown as Walk).walk.step())
  }
  return page.evaluate(() => (window as unknown as Walk).walk.end())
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
