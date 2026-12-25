import { writeFileSync } from 'node:fs'
import {
  expect,
  type APIRequestContext,
  type Browser,
  type BrowserContext,
  type Page,
} from '@playwright/test'

/** Agrees to what is required, on the first visit. */
export async function agree(page: Page) {
  await page.getByRole('checkbox', { name: /Terms of use/ }).check()
  await page.getByRole('checkbox', { name: /Privacy policy/ }).check()
  await page.getByRole('button', { name: 'Continue' }).click()
}

/** An operator signs in to the console; also returns the token. */
export async function operate(browser: Browser) {
  const office = await browser.newContext()
  const root = await office.newPage()
  const listed = root.waitForRequest((request) => request.url().endsWith('/v1/root/tenants'))
  await root.goto('/root/')
  await root.getByRole('button', { name: 'Sign in' }).click()
  await root.getByLabel('Username or email').fill('operator')
  await root.getByRole('textbox', { name: 'Password' }).fill(process.env.OPERATOR_PASSWORD ?? '')
  await root.getByRole('button', { name: 'Sign In' }).click()
  return { root, token: (await (await listed).headerValue('authorization')) ?? '' }
}

/** An operator creates a tenant and invites its administrator; returns the operator's token. */
export async function openTenant(browser: Browser, name: string, admin: string) {
  const { root, token } = await operate(browser)
  await root.getByLabel('Name', { exact: true }).fill(name)
  await root.getByLabel('Email of the first administrator').first().fill(admin)
  await root.getByRole('button', { name: 'Create tenant' }).click()
  await expect(root.getByRole('button', { name: `Suspend ${name}` })).toBeVisible()
  return token
}

/** Names somebody who has done a lot here, so that the next test can let them leave. */
export function leaveBehind({ email, password }: { email: string; password: string }) {
  const { LEAVER } = process.env
  if (LEAVER) writeFileSync(LEAVER, JSON.stringify({ email, password }))
}

/** An administrator invites a client. */
export async function invite(admin: Page, email: string) {
  await admin.getByRole('link', { name: 'People' }).click()
  await admin.getByLabel('Email address').fill(email)
  await admin.getByRole('button', { name: 'Send invitation' }).click()
  await expect(admin.getByText(`on its way to ${email}`)).toBeVisible()
}

interface Mails {
  messages: { ID: string }[]
}

/** Waits for a mail to somebody that has a link like `link`, and returns the link. */
export async function linkFor(request: APIRequestContext, email: string, link: RegExp) {
  let found: string | undefined
  await expect(async () => {
    const query = encodeURIComponent(`to:"${email}"`)
    const mails = await request.get(`https://mail.vivara.localhost/api/v1/search?query=${query}`)
    for (const { ID } of ((await mails.json()) as Mails).messages) {
      const mail = await request.get(`https://mail.vivara.localhost/api/v1/message/${ID}`)
      found ??= link.exec(((await mail.json()) as { Text: string }).Text)?.[0]
    }
    expect(found, `a mail to ${email}`).toBeDefined()
  }).toPass({ timeout: 60_000 })
  return found ?? ''
}

/** Waits for a mail to somebody with this subject, and returns its text. */
export async function mailAbout(
  request: APIRequestContext,
  email: string,
  subject: string,
  timeout = 60_000,
) {
  let text: string | undefined
  await expect(async () => {
    const query = encodeURIComponent(`to:"${email}" subject:"${subject}"`)
    const mails = await request.get(`https://mail.vivara.localhost/api/v1/search?query=${query}`)
    const [first] = ((await mails.json()) as Mails).messages
    expect(first, `${subject} to ${email}`).toBeDefined()
    const mail = await request.get(`https://mail.vivara.localhost/api/v1/message/${first?.ID}`)
    text = ((await mail.json()) as { Text: string }).Text
  }).toPass({ timeout })
  return text ?? ''
}

/** How many mails with this subject somebody has. */
export async function mailsAbout(request: APIRequestContext, email: string, subject: string) {
  const query = encodeURIComponent(`to:"${email}" subject:"${subject}"`)
  const mails = await request.get(`https://mail.vivara.localhost/api/v1/search?query=${query}`)
  return ((await mails.json()) as Mails).messages.length
}

/** Where it is noon now, more or less: mails wait while it is night for who gets them. */
export function dayTimeZone() {
  const ahead = 12 - new Date().getUTCHours()
  return ahead === 0 ? 'UTC' : `Etc/GMT${ahead > 0 ? '-' : '+'}${String(Math.abs(ahead))}`
}

/** Follows an invitation without an account: registers, proves the address, agrees, accepts. */
export async function join(
  context: BrowserContext,
  { email, name, password }: { email: string; name: string; password: string },
) {
  const invitation = await linkFor(context.request, email, /https:\/\/app\.\S+\/join#\S+/)
  const first = await context.newPage()
  await first.goto(invitation)
  await first.getByRole('button', { name: 'Sign in' }).click()
  await first.getByRole('link', { name: 'Register' }).click()
  await first.getByRole('textbox', { name: 'Email' }).fill(email)
  await first.getByRole('textbox', { name: 'Password', exact: true }).fill(password)
  await first.getByRole('textbox', { name: 'Confirm password' }).fill(password)
  await first.getByRole('textbox', { name: 'First name' }).fill(name)
  await first.getByRole('textbox', { name: 'Last name' }).fill('Prueba')
  await first.getByRole('button', { name: 'Register' }).click()
  await first
    .getByText(/verify your email/i)
    .first()
    .waitFor()

  // Mail programs open links in a new tab.
  const page = await context.newPage()
  await page.goto(await linkFor(context.request, email, /https:\/\/auth\.\S+action-token\S+/))
  await agree(page)
  await page.getByRole('button', { name: 'Accept invitation' }).click()
  await page.getByRole('heading', { name: `Hello, ${name}` }).waitFor()
  await first.close()
  return page
}

/** The access token the app sends now. */
export async function tokenOf(page: Page) {
  const sent = page.waitForRequest((request) => request.url().endsWith('/tenant/v1/me/tenants'))
  await page.reload()
  return (await (await sent).headerValue('authorization')) ?? ''
}

export const claimsOf = (authorization: string) =>
  JSON.parse(Buffer.from(authorization.split('.')[1] ?? '', 'base64url').toString()) as Record<
    string,
    unknown
  >
