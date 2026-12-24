import { expect, type Page } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
/** Whom the token names. */
const ME = { personId: '0194d3f0-0000-7000-8000-00000000000a', name: 'Demo Owner' }
const EVA = { personId: uuid(1), name: 'María Fernanda Etxeberria de la Concepción' }
const TITLE = 'Consulta de nutrición deportiva y hábitos'
const soon = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString()
const appointment = {
  id: uuid(2),
  title: TITLE,
  professional: EVA,
  client: ME,
  startsAt: soon(5),
  endsAt: soon(50),
  timeZone: 'Europe/Madrid',
  opensAt: soon(-10),
  status: 'BOOKED',
  questions: 2,
}
/** The same person as the professional. */
const mine = { ...appointment, id: uuid(3), professional: ME, client: EVA, status: 'OPEN' }
const offer = {
  title: TITLE,
  minutes: 45,
  pause: 10,
  timeZone: 'Europe/Madrid',
  hours: ['MONDAY', 'THURSDAY'].map((day) => ({ day, from: '09:00', to: '13:30' })),
  questions: ['¿Tienes alergias o intolerancias?'],
}

/** Plays the service of the appointments; nobody ever opens the room of the client. */
async function fakeSessions(page: Page) {
  const slots = ['T09:00:00Z', 'T09:55:00Z', 'T10:50:00Z'].map((time) => `2030-01-15${time}`)
  const answers = [
    { question: '¿Tienes alergias o intolerancias?', answer: 'A los frutos secos' },
    { question: '¿Qué quieres conseguir?', answer: '' },
  ]
  const text = 'Dormir más.\nBeber agua antes de entrenar.'
  const known: Record<string, object> = {
    'GET professionals': { items: [{ ...EVA, title: TITLE, minutes: 45 }] },
    [`GET professionals/${EVA.personId}/slots`]: { timeZone: 'Europe/Madrid', items: slots },
    'GET me/offer': offer,
    'GET appointments': { items: [appointment, mine] },
    'POST appointments': { id: appointment.id },
    ...Object.fromEntries(
      [appointment, mine].flatMap((one): [string, object][] => [
        [`GET appointments/${one.id}`, one],
        [`GET appointments/${one.id}/answers`, { items: answers }],
        [`GET appointments/${one.id}/note`, { text }],
        [`GET appointments/${one.id}/summary`, { text, shared: true }],
        [`POST appointments/${one.id}/ticket`, { ticket: null }],
      ]),
    ),
  }
  await page.route('**/api/video-sessions/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.split('/v1/')[1] ?? ''
    const answer: object | undefined = known[`${request.method()} ${path}`]
    await route.fulfill(answer ? { json: answer } : { status: 404 })
  })
}

test('an appointment is booked with the keyboard and leads to the waiting room', async ({
  page,
}) => {
  await fakeSessions(page)
  await page.goto('/appointments/new')
  await signIn(page)
  await page.getByRole('radio').first().focus()
  await page.keyboard.press('ArrowRight')
  await page.getByRole('button', { name: 'Book', exact: true }).press('Enter')
  await expect(page.getByRole('heading', { level: 1, name: TITLE })).toBeVisible()
  await page.getByRole('button', { name: 'Join' }).press('Enter')
  await expect(page.getByText(/will let you in in a moment/)).toBeVisible()
})

for (const scheme of ['light', 'dark'] as const) {
  test(`the appointment screens are accessible and fit the screen (${scheme})`, async ({
    page,
    tenancy,
  }, info) => {
    test.setTimeout(90_000)
    tenancy.perms = ['appointments:manage', 'members:read']
    await fakeSessions(page)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    await page.goto('/appointments')
    await signIn(page)
    const screens = [
      ['appointments', '/appointments', 'Appointments'],
      ['book', '/appointments/new', 'Book an appointment'],
      ['offer', '/appointments/offer', 'My hours and questions'],
      ['client', `/appointments/${appointment.id}`, TITLE],
      ['professional', `/appointments/${mine.id}`, TITLE],
    ] as const
    for (const [name, path, heading] of screens) {
      await page.goto(path)
      await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible()
      await expect(page.getByText('Loading…')).toHaveCount(0)
      expect(await violations(page), name).toEqual([])
      expect(await overflow(page), name).toBe(0)
      await page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true })
    }
  })
}
