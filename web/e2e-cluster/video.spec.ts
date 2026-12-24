import { devices, expect, test, type Page } from '@playwright/test'
import { invite, join, leaveBehind, mailAbout, openTenant, tokenOf } from './people'

const { PERSON_PASSWORD: password = '' } = process.env

// A camera and a microphone that play a test picture and a beep.
test.use({
  launchOptions: {
    args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'],
  },
})

/** Waits until pictures of the other person arrive, not just the news that they are there. */
async function sees(page: Page, name: string) {
  await expect(page.getByText(`You are connected with ${name}.`)).toBeVisible()
  const video = page.getByLabel('Video of the other person')
  const shown = () => video.evaluate((it: HTMLVideoElement) => (it.videoWidth ? it.currentTime : 0))
  // The last picture of somebody who is gone stands still.
  const before = await shown()
  await expect.poll(shown).toBeGreaterThan(before + 1)
}

/** Books for the client in so many minutes; returns the address of the appointment. */
async function bookFor(professional: Page, email: string, minutes: number) {
  const start = new Date(Date.now() + minutes * 60_000)
  const local = new Intl.DateTimeFormat('sv', { dateStyle: 'short', timeStyle: 'short' })
  await professional.goto('/appointments/new')
  const form = professional.getByRole('form', { name: 'Book for a client' })
  await form.getByLabel('Find the client').fill(email)
  await form.getByRole('button', { name: email }).click()
  await form.getByLabel('Day and time').fill(local.format(start).replace(' ', 'T'))
  await form.getByRole('button', { name: 'Book' }).click()
  await professional.waitForURL(/\/appointments\/[0-9a-f-]{36}$/)
  return new URL(professional.url()).pathname
}

// Phase 7 exit gate: two browsers join a session in the local cluster, and notes keep their readers.
test('two people meet on video', async ({ browser }) => {
  test.setTimeout(400_000)
  const run = crypto.randomUUID().slice(0, 8)
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${run}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Centro ${run}`, ana.email)
  const professional = await join(await browser.newContext(), ana)
  await invite(professional, leo.email)
  // The client has a phone.
  const client = await join(await browser.newContext(devices['Pixel 7']), leo)

  await test.step('a professional offers appointments, and a client finds a free time', async () => {
    await professional.goto('/appointments/offer')
    await professional.getByLabel('Name').fill('Nutrition')
    await professional.getByRole('button', { name: 'Add a question' }).click()
    await professional.getByRole('textbox', { name: 'Question 1' }).fill('Allergies?')
    await professional.getByRole('button', { name: 'Save' }).click()
    await expect(professional.getByText('Saved.')).toBeVisible()

    await client.goto('/appointments/new')
    await client
      .locator('label')
      .filter({ has: client.getByRole('radio') })
      .last()
      .click()
    await client.getByRole('button', { name: 'Book', exact: true }).click()
    await expect(client.getByRole('heading', { name: 'Nutrition with Ana Prueba' })).toBeVisible()
    await mailAbout(client.request, ana.email, 'New appointment: Nutrition')
  })

  await test.step('whoever cancels tells the other', async () => {
    await client.getByRole('button', { name: 'Cancel the appointment' }).click()
    await client
      .getByRole('alertdialog')
      .getByRole('button', { name: 'Cancel the appointment' })
      .click()
    await expect(client.getByText('Cancelled')).toBeVisible()
    await mailAbout(client.request, ana.email, 'Appointment cancelled: Nutrition')
  })

  const address = await bookFor(professional, leo.email, 10)
  const api = `/api/video-sessions/v1${address}`

  await test.step('the client answers and waits for the professional', async () => {
    await mailAbout(client.request, leo.email, 'New appointment: Nutrition')
    await client.goto(address)
    await client.getByRole('button', { name: 'Agree and answer' }).click()
    await client.getByLabel('Allergies?').fill('Nuts')
    // The service hears of the consent a moment later.
    await expect(async () => {
      await client.getByRole('button', { name: 'Save' }).click()
      await expect(client.getByText('Saved.')).toBeVisible({ timeout: 2000 })
    }).toPass()
    await client.getByRole('button', { name: 'Join' }).click()
    await expect(client.getByText('Ana Prueba will let you in in a moment.')).toBeVisible()
  })

  await test.step('both see each other, and again after one came back', async () => {
    await professional.goto(address)
    await expect(professional.getByText('Nuts')).toBeVisible()
    await professional.getByRole('button', { name: 'Open the room' }).click()
    await Promise.all([sees(professional, 'Leo Prueba'), sees(client, 'Ana Prueba')])
    await client.getByRole('button', { name: 'Leave' }).click()
    await expect(professional.getByText(/The other person is not here yet/)).toBeVisible()
    await client.getByRole('button', { name: 'Join' }).click()
    await Promise.all([sees(professional, 'Leo Prueba'), sees(client, 'Ana Prueba')])
    await client.reload()
    await client.getByRole('button', { name: 'Join' }).click()
    await Promise.all([sees(professional, 'Leo Prueba'), sees(client, 'Ana Prueba')])
  })

  await test.step('a note stays private, a summary is shared', async () => {
    const note = professional.getByRole('form', { name: 'Private note' })
    await note.getByRole('textbox').fill('Tired')
    await note.getByRole('button', { name: 'Save' }).click()
    await expect(note.getByText('Saved.')).toBeVisible()
    const summary = professional.getByRole('form', { name: 'Summary of the session' })
    await summary.getByRole('textbox').fill('Sleep more')
    await summary.getByRole('button', { name: 'Save' }).click()
    await expect(summary.getByText('Saved.')).toBeVisible()

    // The client's own token, asking the service without the page.
    const headers = { Authorization: await tokenOf(client) }
    const read = async (what: string) =>
      (await client.request.get(`${api}/${what}`, { headers })).status()
    expect([await read('answers'), await read('note'), await read('summary')]).toEqual([
      200, 404, 404,
    ])
    await summary.getByLabel('Share with the client').check()
    await summary.getByRole('button', { name: 'Save' }).click()
    await expect(summary.getByLabel('Shared with the client')).toBeDisabled()
    expect([await read('note'), await read('summary')]).toEqual([404, 200])
  })

  await test.step('the end is the end for both', async () => {
    await client.getByRole('button', { name: 'Join' }).click()
    await sees(client, 'Ana Prueba')
    await professional.getByRole('button', { name: 'End the session for both' }).click()
    await expect(professional.getByText('The session has ended')).toBeVisible()
    await expect(client.getByText('The session has ended')).toBeVisible({ timeout: 30_000 })
    await expect(client.getByText('Sleep more')).toBeVisible()
    const headers = { Authorization: await tokenOf(client) }
    expect((await client.request.post(`${api}/ticket`, { headers })).status()).toBe(409)
  })
  leaveBehind(leo)
})
