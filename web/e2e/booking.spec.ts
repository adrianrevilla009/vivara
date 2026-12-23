import { expect, type Page } from '@playwright/test'
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const DAY = '2030-01-15'
const gymClass = {
  id: uuid(1),
  name: 'Yoga suave para la espalda y el suelo pélvico',
  place: 'Centro deportivo de la Ribera',
  timeZone: 'Atlantic/Canary',
  instructor: 'María Fernanda Etxeberria',
  startsAt: `${DAY}T18:00:00Z`,
  endsAt: `${DAY}T19:00:00Z`,
  opensAt: '2025-01-01T00:00:00Z',
  status: 'SCHEDULED',
  capacity: 12,
  taken: 11,
  waiting: 0,
  waitlist: 5,
  credits: 2,
  booking: null as object | null,
}
const booking = {
  id: uuid(2),
  status: 'BOOKED',
  code: 'K7MP-2XQT',
  freeUntil: `${DAY}T06:00:00Z`,
}
const weekly = {
  id: uuid(3),
  name: gymClass.name,
  place: gymClass.place,
  room: 'Sala 1',
  instructor: { personId: uuid(20), name: gymClass.instructor },
  day: 'TUESDAY',
  time: '18:00',
  from: '2026-12-01',
  until: null,
}
const place = {
  id: uuid(4),
  name: gymClass.place,
  timeZone: 'Atlantic/Canary',
  rooms: [{ id: uuid(5), name: 'Sala 1', capacity: 20 }],
  closedDays: ['2030-01-01'],
}
const type = {
  id: uuid(6),
  name: gymClass.name,
  minutes: 60,
  capacity: 12,
  waitlist: 5,
  credits: 2,
  opensHoursBefore: 168,
  cancelHoursBefore: 12,
}
const people = ['Eva', 'Ana Belén de la Concepción'].map((name, i) => ({
  id: uuid(30 + i),
  personId: uuid(40 + i),
  name,
  email: `person${i}@a-rather-long-company-name.example`,
  role: 'CLIENT',
  joinedAt: '2026-12-01T10:30:00Z',
}))
const list = ['BOOKED', 'ATTENDED'].map((status, i) => ({
  id: uuid(50 + i),
  personId: uuid(40 + i),
  status,
  bookedAt: '2026-12-01T10:30:00Z',
}))

/** Plays the booking and notification services for one class, which can be booked. */
async function fakeBooking(page: Page) {
  let now = gymClass
  const answers: Record<string, () => unknown> = {
    classes: () => ({ items: [now, { ...gymClass, id: uuid(9), taken: 12, waiting: 2 }] }),
    bookings: () => ({ items: now.booking ? [now] : [] }),
    [`classes/${gymClass.id}`]: () => now,
    [`classes/${gymClass.id}/list`]: () => ({ items: list }),
    locations: () => ({ items: [place] }),
    'class-types': () => ({ items: [type] }),
    'weekly-classes': () => ({ items: [weekly] }),
    policy: () => ({ mostUpcoming: 10, strikes: 3 }),
  }
  await page.route('**/api/booking/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.split('/v1/')[1] ?? ''
    if (request.method() === 'POST' && path.endsWith('/bookings')) {
      now = { ...gymClass, taken: 12, booking }
      await route.fulfill({ status: 201, json: { id: booking.id } })
    } else {
      const answer = answers[path]
      await route.fulfill(answer ? { json: answer() } : { status: 404 })
    }
  })
  await page.route('**/api/notification/v1/**', (route) =>
    route.request().url().endsWith('/preferences')
      ? route.fulfill({
          json: {
            email: true,
            push: true,
            quietHours: { from: '22:00', to: '08:00' },
            remindHoursBefore: 24,
          },
        })
      : route.fulfill({ status: 204 }),
  )
  await page.route('**/api/tenant/v1/members?*', (route) =>
    route.fulfill({ json: { items: people, next: null } }),
  )
}

test('a class is booked with the keyboard alone', async ({ page }) => {
  await fakeBooking(page)
  await page.goto(`/timetable/${DAY}`)
  await signIn(page)
  await page.getByRole('button', { name: /^Book / }).press('Enter')
  await expect(page.getByText('K7MP-2XQT')).toBeVisible()
  await expect(page.getByRole('button', { name: /^Cancel booking/ })).toBeVisible()
  // The place is an hour behind Madrid, so its zone is named.
  await expect(page.getByText(/18:00\s*[–-]\s*19:00 (GMT|WET)/).first()).toBeVisible()
})

for (const scheme of ['light', 'dark'] as const) {
  test(`the booking screens are accessible and fit the screen (${scheme})`, async ({
    page,
    tenancy,
  }, info) => {
    test.setTimeout(90_000)
    tenancy.perms = ['classes:manage', 'bookings:manage', 'members:read']
    await fakeBooking(page)
    await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
    await page.goto(`/timetable/${DAY}`)
    await signIn(page)
    await page.getByRole('button', { name: /^Book / }).click()
    await expect(page.getByText('K7MP-2XQT')).toBeVisible()
    const screens = [
      ['timetable', `/timetable/${DAY}`, 'Timetable'],
      ['bookings', '/bookings', 'My classes'],
      ['class', `/classes/${gymClass.id}`, gymClass.name],
      ['planning', '/planning', 'Planning'],
      ['setup', '/planning/setup', 'Places, types and rules'],
      ['notifications', '/notifications', 'Notifications'],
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
