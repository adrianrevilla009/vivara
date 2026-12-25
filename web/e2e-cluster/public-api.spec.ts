import { execFileSync } from 'node:child_process'
import { createHmac } from 'node:crypto'
import { expect, test, type APIRequestContext, type Page } from '@playwright/test'
import { claimsOf, invite, join, leaveBehind, openTenant, operate, tokenOf } from './people'

const { PERSON_PASSWORD: password = '' } = process.env
const TOKENS = 'https://auth.vivara.localhost/realms/vivara/protocol/openid-connect/token'
const LIMIT = 120

const ASK = `fetch(process.argv[1])
  .then(async (it) => it.ok ? process.stdout.write(await it.text()) : process.exit(1))`

interface Message {
  id: string
  at: string
  signature: string
  body: string
}

/** What arrived at the played tool of the centre, oldest first. */
const heard = (name: string) =>
  JSON.parse(
    execFileSync('kubectl', [
      ...['--context', 'k3d-vivara', '-n', 'vivara-webhook-fake', 'exec', 'deploy/webhook-fake'],
      ...['--', 'node', '-e', ASK, `http://localhost:8080/_test/${name}`],
    ]).toString(),
  ) as Message[]

const signed = ({ id, at, body }: Message, secret: string) => {
  const key = Buffer.from(secret.replace('whsec_', ''), 'base64')
  return `v1,${createHmac('sha256', key).update(`${id}.${at}.${body}`).digest('base64')}`
}

/** What a card shows once. */
async function shown(page: Page, card: string) {
  const values = page.getByRole('region', { name: card }).locator('code')
  await expect(values.first()).toBeVisible()
  return values.allTextContents()
}

const tokenFor = (request: APIRequestContext, client_id = '', client_secret = '') =>
  request.post(TOKENS, { form: { grant_type: 'client_credentials', client_id, client_secret } })

/** The answers to more questions than a key may ask in a minute. */
async function insist(ask: () => Promise<number>) {
  const answers: number[] = []
  while (answers.length < LIMIT + 40) {
    answers.push(...(await Promise.all(Array.from({ length: 10 }, ask))))
  }
  return new Set(answers)
}

test('a program works for a centre and hears what happens in it', async ({ browser, request }) => {
  test.setTimeout(700_000)
  const run = crypto.randomUUID().slice(0, 8)
  const [ana, leo] = ['Ana', 'Leo'].map((name) => ({
    email: `${name.toLowerCase()}-${run}@example.com`,
    name,
    password,
  }))
  if (!ana || !leo) return
  await openTenant(browser, `Centro ${run}`, ana.email)
  const admin = await join(await browser.newContext(), ana)
  const tool = `shaky-${run}`
  let client: string[] = []
  let secret = ''
  const signIn = async () => {
    const { access_token } = (await (await tokenFor(request, ...client)).json()) as {
      access_token: string
    }
    return { Authorization: `Bearer ${access_token}` }
  }

  await test.step('an administrator makes a key and a webhook', async () => {
    await admin.getByRole('link', { name: 'Other tools' }).click()
    await admin.getByLabel('What is it for?').fill('Website')
    await admin.getByLabel('Read who is in the centre').check()
    await admin.getByLabel('Plan classes, places and closed days').check()
    await admin.getByRole('button', { name: 'Create the key' }).click()
    client = await shown(admin, 'Your new key')
    const address = `http://webhook-fake.vivara-webhook-fake.svc:8080/${tool}`
    await admin.getByLabel('Address').fill(address)
    await admin.getByLabel('People who join, leave or change role').check()
    await admin.getByRole('button', { name: 'Add the webhook' }).click()
    secret = (await shown(admin, 'The secret of your new webhook'))[0] ?? ''
    expect(secret).toMatch(/^whsec_/)
  })

  await test.step('the program does what its key allows, and nothing else', async () => {
    const headers = await signIn()
    const people = await request.get('/api/tenant/v1/members', { headers })
    expect(await people.json()).toMatchObject({ items: [{ email: ana.email }] })
    const key = crypto.randomUUID()
    const add = () =>
      request.post('/api/booking/v1/locations', {
        headers: { ...headers, 'Idempotency-Key': key },
        data: { name: 'From the website', timeZone: 'Europe/Madrid' },
      })
    // The booking service hears of the new centre a moment later.
    await expect.poll(async () => (await add()).status(), { timeout: 60_000 }).toBe(201)
    expect((await add()).status(), 'the same again').toBe(201)
    const places = await request.get('/api/booking/v1/locations', { headers })
    expect(((await places.json()) as { items: unknown[] }).items).toHaveLength(1)

    const refused = ['tenant/v1/invitations', 'tenant/v1/me/tenants', 'integration/v1/api-keys']
    for (const path of refused) {
      const answer = await request.get(`/api/${path}`, { headers })
      expect(answer.status(), path).toBe(403)
      expect(await answer.json()).toMatchObject({ code: 'platform.forbidden' })
    }
  })

  await test.step('the webhook hears of a new person, also after it failed', async () => {
    await invite(admin, leo.email)
    const person = claimsOf(await tokenOf(await join(await browser.newContext(), leo))).sub
    await expect.poll(() => heard(tool).length, { timeout: 180_000, intervals: [5_000] }).toBe(2)
    const [first, second] = heard(tool)
    if (!first || !second) return
    expect(second).toMatchObject({ id: first.id, body: first.body })
    for (const message of [first, second]) {
      expect(message.signature).toBe(signed(message, secret))
      expect(Math.abs(Date.now() / 1000 - Number(message.at))).toBeLessThan(300)
    }
    expect(JSON.parse(second.body)).toMatchObject({
      id: second.id,
      type: 'member.changed',
      data: { personId: person, change: 'JOINED', role: 'CLIENT' },
    })
  })

  await test.step('the administrator sees it and sends it again', async () => {
    await admin.getByRole('link', { name: 'Other tools' }).click()
    await admin.getByRole('button', { name: /^Sent messages to/ }).click()
    const sent = admin.getByRole('list', { name: 'Sent messages' })
    await expect(sent.getByText(/2 attempts/)).toBeVisible()
    await expect(sent.getByText('Arrived')).toBeVisible()
    await sent.getByRole('button', { name: /^Send again/ }).click()
    await expect.poll(() => heard(tool).length, { timeout: 60_000 }).toBe(3)
  })

  await test.step('a program that asks too much waits, and people do not', async () => {
    const headers = await signIn()
    const asKey = await insist(async () =>
      (await request.get('/api/booking/v1/locations', { headers })).status(),
    )
    expect(asKey).toEqual(new Set([200, 429]))
    const stopped = await request.get('/api/booking/v1/locations', { headers })
    expect(await stopped.json()).toMatchObject({ code: 'platform.too-many-requests' })
    expect(Number(stopped.headers()['retry-after'])).toBeGreaterThan(0)

    const Authorization = await tokenOf(admin)
    // Nobody gets into another one's count, or into any, by writing the header themselves.
    const asAna = { Authorization, 'x-vivara-key-of': String(claimsOf(headers.Authorization).tid) }
    const asPerson = await insist(async () =>
      (await request.get('/api/booking/v1/locations', { headers: asAna })).status(),
    )
    expect(asPerson).toEqual(new Set([200]))
  })

  await test.step('the key of a suspended centre rests, and works again afterwards', async () => {
    const before = claimsOf((await signIn()).Authorization)
    const { token } = await operate(browser)
    const answers = async (status: string, expected: number) => {
      const change = await request.put(`/api/tenant/v1/root/tenants/${String(before.tid)}/status`, {
        headers: { Authorization: token },
        data: { status },
      })
      expect(change.status()).toBe(204)
      await expect
        .poll(async () => (await tokenFor(request, ...client)).status(), { timeout: 120_000 })
        .toBe(expected)
    }
    await answers('SUSPENDED', 401)
    await answers('ACTIVE', 200)
    const { key_id, sub } = claimsOf((await signIn()).Authorization)
    expect(key_id).toBe(before.key_id)
    expect(sub).toBe(before.sub)
    // The administrator's token follows a moment later.
    await expect(async () => {
      await admin.goto('/')
      await admin.getByRole('link', { name: 'Other tools' }).click({ timeout: 5_000 })
    }).toPass({ timeout: 120_000 })
  })

  await test.step('a removed key opens nothing', async () => {
    await admin.getByRole('button', { name: 'Remove the key Website' }).click()
    await admin.getByRole('alertdialog').getByRole('button', { name: 'Remove' }).click()
    await expect(admin.getByText('There are no keys.')).toBeVisible()
    expect((await tokenFor(request, ...client)).status()).toBe(401)
  })
  leaveBehind(leo)
})
