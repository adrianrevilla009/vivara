import { writeFileSync } from 'node:fs'
import { expect, test } from '@playwright/test'
import { invite, join, mailAbout, openTenant } from './people'

const { PERSON_PASSWORD: password = '', BOOKING_FILE = '' } = process.env

const zone = 'Europe/Madrid'
const inZone = (instant: Date, options: Intl.DateTimeFormatOptions) =>
  new Intl.DateTimeFormat('sv', { timeZone: zone, ...options }).format(instant)

// Phase 4 exit gate: planning, booking, the waitlist and the mails about them.
test('the only seat goes to one person and then to the one who waited', async ({ browser }) => {
  test.setTimeout(400_000)
  const run = crypto.randomUUID().slice(0, 8)
  const yoga = `Yoga ${run}`
  const [ana, leo] = ['ana', 'leo'].map((name) => ({
    email: `${name}-${run}@example.com`,
    name: name === 'ana' ? 'Ana' : 'Leo',
    password,
  }))
  if (!ana || !leo) return

  await openTenant(browser, `Centro ${run}`, ana.email)
  const admin = await join(await browser.newContext(), ana)
  await invite(admin, leo.email)
  const client = await join(await browser.newContext(), leo)

  await admin.getByRole('link', { name: 'Planning' }).click()
  await admin.getByRole('link', { name: 'Places, types and rules' }).click()
  const place = admin.getByRole('form', { name: 'New place' })
  await place.getByLabel('Name').fill('Sede')
  await place.getByLabel('Time zone').selectOption(zone)
  await place.getByRole('button', { name: 'Add' }).click()
  const room = admin.getByRole('form', { name: 'New room in Sede' })
  await room.getByLabel('New room').fill('Sala')
  await room.getByLabel('Places').fill('10')
  await room.getByRole('button', { name: 'Add room' }).click()
  await expect(admin.getByRole('list', { name: 'Rooms of Sede' })).toContainText('Sala')
  const type = admin.getByRole('form', { name: 'New type of class' })
  await type.getByLabel('Name of the type').fill(yoga)
  await type.getByLabel('Places').fill('1')
  await type.getByRole('button', { name: 'Add' }).click()
  await expect(admin.getByRole('region', { name: 'Types of class' })).toContainText(yoga)

  // Reminders come at any hour here, also when this runs at night.
  await client.goto('/notifications')
  await client.getByLabel('No reminders at night').uncheck()
  await client.getByRole('button', { name: 'Save' }).click()
  await expect(client.getByText('Saved.')).toBeVisible()

  // In a day and ten minutes, so that the reminder of the day before is due during this test.
  const start = new Date(Date.now() + 24 * 3_600_000 + 10 * 60_000)
  const date = inZone(start, { dateStyle: 'short' })
  await admin.getByRole('link', { name: 'Back to the planning' }).click()
  await admin.getByLabel('Repeat').selectOption('once')
  await admin.getByLabel('Day', { exact: true }).fill(date)
  await admin.getByLabel('Time at the place').fill(inZone(start, { timeStyle: 'short' }))
  await admin.getByRole('button', { name: 'Plan', exact: true }).click()
  await expect(admin.getByText('Saved.')).toBeVisible()

  // The day here can differ from the day at the place.
  const here = new Intl.DateTimeFormat('sv').format(start)
  await admin.goto(`/timetable/${here}`)
  await admin.getByRole('button', { name: `Book ${yoga}` }).click()
  await expect(admin.getByText(/Your code: /)).toBeVisible()
  await mailAbout(admin.request, ana.email, `Booking confirmed: ${yoga}`)

  await client.goto(`/timetable/${here}`)
  await client.getByRole('button', { name: `Join the waitlist of ${yoga}` }).click()
  await expect(client.getByText('On the waitlist')).toBeVisible()

  await admin.getByRole('button', { name: `Cancel booking of ${yoga}` }).click()
  await admin.getByRole('alertdialog').getByRole('button', { name: 'Cancel booking' }).click()
  await expect(admin.getByText('Full, 0 on the waitlist')).toBeVisible()

  const text = await mailAbout(client.request, leo.email, `You have a place: ${yoga}`)
  expect(text).toContain('Sede')
  await client.goto('/bookings')
  await expect(client.getByText(/Your code: [A-Z0-9]{4}-[A-Z0-9]{4}/)).toBeVisible()
  const file = client.waitForEvent('download')
  await client.getByRole('button', { name: 'Download for my calendar' }).click()
  expect((await file).suggestedFilename()).toBe('vivara.ics')

  writeFileSync(
    BOOKING_FILE,
    JSON.stringify({ email: leo.email, subject: `Reminder: ${yoga}`, class: yoga }),
  )
})
