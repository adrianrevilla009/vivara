import { expect, type Page } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
/** Whom the token names. */
const ME = '0194d3f0-0000-7000-8000-00000000000a'
const EVA = { personId: uuid(1), name: 'María Fernanda Etxeberria de la Concepción' }
const PAIR = uuid(2)
const GROUP = uuid(3)
const at = '2030-01-14T09:30:00Z'
const members = [
  { ...EVA, read: 2, here: true },
  { personId: ME, name: 'Demo Owner', read: 1, here: true },
]

/** Plays the chat service with one conversation that can be written in; `away` cuts it off. */
async function fakeChat(page: Page) {
  const link = { away: false }
  const written = [
    { number: 1, authorId: EVA.personId, text: '¿Vienes mañana a las 7:30?', writtenAt: at },
    { number: 2, authorId: ME, text: 'Sí.\nLlevo la esterilla.', writtenAt: at },
    { number: 3, authorId: EVA.personId, text: null, writtenAt: at },
  ]
  const conversation = () => ({
    title: null,
    members,
    last: written.length,
    moderated: 0,
    activeAt: at,
  })
  const pair = () => ({ ...conversation(), id: PAIR, unread: 2 })
  const group = () => ({ ...conversation(), id: GROUP, unread: 0, title: 'Grupo de las 7:30' })
  const report = {
    id: uuid(4),
    author: EVA.name,
    text: 'Unapalabramuylargaquenocabeenlapantalladeunteléfonoporquenotieneespacios',
    writtenAt: at,
    reasons: ['Insulta', 'No tiene cabida aquí'],
  }
  const known: Record<string, () => object> = {
    'GET people': () => ({ items: [EVA] }),
    'GET conversations': () => ({ items: [pair(), group()], next: null }),
    [`GET conversations/${PAIR}`]: pair,
    [`GET conversations/${GROUP}`]: group,
    [`GET conversations/${PAIR}/messages`]: () => ({ items: written }),
    [`GET conversations/${GROUP}/messages`]: () => ({ items: written }),
    'GET reports': () => ({ items: [report] }),
  }
  const texts = new Map<string, object>()
  await page.route('**/api/chat/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.split('/v1/')[1] ?? ''
    if (link.away) {
      await route.abort('connectionreset')
    } else if (path === 'stream') {
      await route.fulfill({ contentType: 'text/event-stream', body: 'event: ready\ndata: {}\n\n' })
    } else if (request.method() === 'PUT') {
      await route.fulfill({ status: 204 })
    } else if (request.method() === 'POST') {
      const key = (await request.headerValue('idempotency-key')) ?? ''
      const { text } = request.postDataJSON() as { text: string }
      const next = { number: written.length + 1, authorId: ME, text, writtenAt: at }
      if (!texts.has(key)) {
        texts.set(key, next)
        written.push(next)
      }
      await route.fulfill({ status: 201, json: texts.get(key) })
    } else {
      const answer = known[`${request.method()} ${path}`]
      await route.fulfill(answer ? { json: answer() } : { status: 404 })
    }
  })
  return { link, written }
}

test('a message written without a connection arrives when it is back', async ({ page }) => {
  const { link, written } = await fakeChat(page)
  await page.goto(`/messages/${PAIR}`)
  await signIn(page)
  const field = page.getByLabel('Your message')
  await field.fill('Hola')
  await field.press('Enter')
  const log = page.getByRole('log')
  await expect(log.getByText('Hola')).toBeVisible()
  await expect(log.getByText('Sending…')).toHaveCount(0)

  link.away = true
  await field.fill('¿Hay alguien?')
  await field.press('Enter')
  await expect(log.getByText('Sending…')).toBeVisible()
  await expect(log.getByText('¿Hay alguien?')).toBeInViewport()
  link.away = false
  await expect(log.getByText('Sending…')).toHaveCount(0)
  await expect(log.getByText('¿Hay alguien?')).toHaveCount(1)
  expect(written.map(({ text }) => text).slice(3)).toEqual(['Hola', '¿Hay alguien?'])
})

for (const scheme of ['light', 'dark'] as const) {
  test(`the message screens are accessible and fit the screen (${scheme})`, async ({
    page,
    tenancy,
  }, info) => {
    test.setTimeout(90_000)
    tenancy.perms = ['chat:moderate', 'members:read']
    await fakeChat(page)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    await page.goto('/messages')
    await signIn(page)
    const screens = [
      ['messages', '/messages', 'Messages'],
      ['pair', `/messages/${PAIR}`, EVA.name],
      ['group', `/messages/${GROUP}`, 'Grupo de las 7:30'],
      ['new', '/messages/new', 'New conversation'],
      ['reports', '/messages/reports', 'Reported messages'],
    ] as const
    for (const [name, path, heading] of screens) {
      await page.goto(path)
      await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible()
      await expect(page.getByText('Loading…')).toHaveCount(0)
      if (name === 'pair') {
        await page.getByRole('button', { name: /^Report the message/ }).click()
      }
      expect(await violations(page), name).toEqual([])
      expect(await overflow(page), name).toBe(0)
      await page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true })
    }
  })
}
