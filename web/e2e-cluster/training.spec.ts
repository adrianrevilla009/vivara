import { expect, test, type Page } from '@playwright/test'
import { invite, join, leaveBehind, openTenant } from './people'

const { PERSON_PASSWORD: password = '' } = process.env

/** The service hears of a consent and of a new member a moment after the page does. */
const soon = { timeout: 60_000, intervals: [2_000] }

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })

async function logSquats(page: Page, title: string, kg: string) {
  await page.goto('/training/log')
  await page.getByLabel('Name', { exact: true }).fill(title)
  await button(page, 'Add a set').click()
  await page.getByLabel('Exercise').selectOption('Back squat')
  await page.getByLabel('Repetitions').fill('5')
  await page.getByLabel('Weight (kg)').fill(kg)
  await expect(async () => {
    await button(page, 'Save').click()
    await expect(page.getByRole('link', { name: 'Back to the overview' })).toBeVisible({
      timeout: 3_000,
    })
  }).toPass(soon)
}

/** Opens the workout of the day and its leaderboard. */
async function leaderboard(page: Page) {
  await page.goto('/training/wods')
  await page.getByText('Leaderboard', { exact: true }).click()
}

const run = (start: string) => {
  const points = [0, 1, 2, 3, 4, 5].map((minute) => {
    const time = new Date(Date.parse(start) + minute * 60_000).toISOString()
    return `<trkpt lat="${40.4 + minute * 0.0018}" lon="-3.7"><time>${time}</time></trkpt>`
  })
  return `<?xml version="1.0"?>
    <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
    <trk><name>Along the river</name><trkseg>${points.join('')}</trkseg></trk></gpx>`
}

// Phase 8 exit gate: the journeys, leaderboards that respect the opt-in, imports that repeat.
test('people train, get better and compare themselves', async ({ browser }) => {
  test.setTimeout(700_000)
  const id = crypto.randomUUID().slice(0, 8)
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${id}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Box ${id}`, ana.email)
  const coach = await join(await browser.newContext(), ana)
  await invite(coach, leo.email)
  const client = await join(await browser.newContext(), leo)

  await test.step('nothing is written without the consent; then records are kept', async () => {
    await client.goto('/training/log')
    await expect(client.getByText('Training needs your consent')).toBeVisible()
    await button(client, 'Agree and start').click()
    await expect(client.getByRole('form', { name: 'What I did' })).toBeVisible()
    await logSquats(client, 'First day', '100')
    await expect(client.getByText('5 × 100 kg')).toBeVisible()
    await logSquats(client, 'Second day', '105')
    await expect(client.getByText('5 × 105 kg')).toBeVisible()
    await logSquats(client, 'Easy day', '60')
    await expect(client.getByText('Your workout is logged.')).toBeVisible()
    await client.goto('/training/records')
    await expect(client.getByText('5 × 105 kg')).toBeVisible()
    await expect(client.getByText('5 × 100 kg')).toHaveCount(0)
  })

  await test.step('a coach writes a program and sees how far somebody is, not what they did', async () => {
    await coach.goto('/training/programs/new')
    await coach.getByLabel('Name', { exact: true }).fill('Strong legs')
    await coach.getByLabel('Name of the session').fill('Heavy squats')
    await button(coach, 'Add an exercise to session 1').click()
    await coach.getByLabel('Exercise', { exact: true }).selectOption('Back squat')
    await coach.getByLabel('Sets').fill('2')
    await coach.getByLabel('Repetitions').fill('5')
    await coach.getByLabel('Weight (kg)').fill('80')
    await button(coach, 'Save the program').click()
    await expect(coach.getByText('1 session')).toBeVisible()
    await coach.getByLabel('Person', { exact: true }).fill('Leo')
    await coach.getByRole('button', { name: /^Leo Prueba/ }).click()
    await expect(async () => {
      await button(coach, 'Give').click()
      await expect(coach.getByText('0 of 1 sessions done')).toBeVisible({ timeout: 3_000 })
    }).toPass(soon)

    await client.goto('/training')
    await client.getByRole('link', { name: 'Log it: Heavy squats' }).click()
    await expect(client.getByRole('group', { name: /^Set \d/ })).toHaveCount(2)
    await button(client, 'Save').click()
    await expect(client.getByText('Your workout is logged.')).toBeVisible()
    await coach.goto('/training/programs')
    await expect(coach.getByText('1 of 1 sessions done')).toBeVisible()
  })

  await test.step('others see a result only while its person wants it', async () => {
    await coach.goto('/training/wods')
    await coach.getByLabel('Name', { exact: true }).fill('Burner')
    await coach.getByLabel('What to do').fill('21-15-9\nThrusters\nPull-ups')
    await button(coach, 'Publish').click()
    await expect(coach.getByRole('article', { name: 'Burner' })).toBeVisible()

    await client.goto('/training/wods')
    await button(client, 'Note my result').click()
    const form = client.getByRole('form', { name: 'My result' })
    await form.getByLabel('Time (min:s)').fill('8:30')
    await button(client, 'Save').first().click()
    await expect(client.getByText('My result: 8:30')).toBeVisible()
    await leaderboard(coach)
    await expect(coach.getByText('Nobody shows a result here yet.')).toBeVisible()

    const choice = client.getByRole('form', { name: 'Me on leaderboards' })
    await choice.getByLabel('Show my results to people of this centre').check()
    await choice.getByLabel('Name that others see').fill('Lightning')
    await choice.getByRole('button', { name: 'Save' }).click()
    await expect(choice.getByText('Saved.')).toBeVisible()
    await leaderboard(coach)
    await expect(coach.getByRole('list', { name: 'Leaderboard' })).toContainText(/Lightning.*8:30/)
  })

  await test.step('a file of a watch can come twice', async () => {
    await client.goto('/figures')
    const buffer = Buffer.from(run(new Date(Date.now() - 86_400_000).toISOString()))
    const file = { name: 'run.gpx', mimeType: 'application/gpx+xml', buffer }
    await client.getByLabel('File (ZIP, XML, FIT or GPX)').setInputFiles(file)
    await button(client, 'Take it in').click()
    await expect(client.getByText('New: 1 workout and 0 figures of days.')).toBeVisible()
    await button(client, 'Take it in').click()
    await expect(client.getByText('We knew all of it already.')).toBeVisible()
    await client.goto('/training')
    await expect(client.getByRole('link', { name: 'Along the river' })).toHaveCount(1)
  })

  await test.step('whoever takes the consent back is gone from the leaderboard', async () => {
    await client.goto('/consents')
    // The box shows what is stored, so it changes only when the answer is there.
    const consent = client.getByRole('checkbox', { name: /Health data/ })
    await consent.click()
    await expect(client.getByText('Saved.')).toBeVisible()
    await expect(consent).not.toBeChecked()
    await expect(async () => {
      await leaderboard(coach)
      await expect(coach.getByText('Nobody shows a result here yet.')).toBeVisible({
        timeout: 3_000,
      })
    }).toPass(soon)
  })
  leaveBehind(leo)
})
