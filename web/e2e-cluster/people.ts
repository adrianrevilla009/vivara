import { expect, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test'

/** Agrees to what is required, on the first visit. */
export async function agree(page: Page) {
  await page.getByRole('checkbox', { name: /Terms of use/ }).check()
  await page.getByRole('checkbox', { name: /Privacy policy/ }).check()
  await page.getByRole('button', { name: 'Continue' }).click()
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
