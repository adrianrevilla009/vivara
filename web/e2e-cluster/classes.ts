import { expect, type Page } from '@playwright/test'

const zone = 'Europe/Madrid'
const inZone = (instant: Date, options: Intl.DateTimeFormatOptions) =>
  new Intl.DateTimeFormat('sv', { timeZone: zone, ...options }).format(instant)

/** A place with a room, and a type of class with one seat. */
export async function setUp(admin: Page, name: string, credits = 0) {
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
  await type.getByLabel('Name of the type').fill(name)
  await type.getByLabel('Places').fill('1')
  await type.getByLabel(/^Credits/).fill(String(credits))
  await type.getByRole('button', { name: 'Add' }).click()
  await expect(admin.getByRole('region', { name: 'Types of class' })).toContainText(name)
}

/** Plans the only type of class once. */
export async function plan(admin: Page, start: Date) {
  const date = inZone(start, { dateStyle: 'short' })
  await admin.getByRole('link', { name: 'Back to the planning' }).click()
  await admin.getByLabel('Repeat').selectOption('once')
  await admin.getByLabel('Day', { exact: true }).fill(date)
  await admin.getByLabel('Time at the place').fill(inZone(start, { timeStyle: 'short' }))
  await admin.getByRole('button', { name: 'Plan', exact: true }).click()
  await expect(admin.getByText('Saved.')).toBeVisible()
}
