import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { ROOT } from '@/auth/session'
import { RootApp } from '@/root-app'
import { noSession, open, resumed, TENANT } from '@/test/app'
import { json, noContent, problem, stubRoutes } from '@/test/fakes'

const tenant = {
  id: TENANT,
  name: 'Gimnasio Norte',
  type: 'GYM',
  plan: 'STARTER',
  status: 'ACTIVE',
  timeZone: 'Europe/Madrid',
  locale: 'es',
  createdAt: '2026-12-01T10:30:00Z',
}

function start(routes: Parameters<typeof stubRoutes>[0] = {}) {
  const sent = stubRoutes({
    'GET /tenant/v1/root/tenants': () => json({ items: [tenant], next: null }),
    ...routes,
  })
  const manager = open(ROOT, ROOT)
  resumed(manager, () => ({}))
  render(<RootApp userManager={manager} />)
  return sent
}

test('operators have a sign-in of their own, which returns to the console', async () => {
  const manager = open(ROOT, ROOT)
  expect(manager.settings.redirect_uri).toMatch(/\/root\/$/)
  noSession(manager)
  const redirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue(undefined)
  render(<RootApp userManager={manager} />)
  expect(await screen.findByRole('heading', { name: 'Sign in as an operator' })).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  expect(redirect).toHaveBeenCalledWith({ state: ROOT, ui_locales: 'en' })
})

test('a tenant is created with its first administrator', async () => {
  const sent = start({ 'POST /tenant/v1/root/tenants': () => json({ id: TENANT }, 201) })
  const create = await screen.findByRole('button', { name: 'Create tenant' })
  await userEvent.click(create)
  expect(await screen.findByText(/at most 120 characters/)).toBeVisible()

  await userEvent.type(screen.getByLabelText('Name'), 'Clínica Sur')
  await userEvent.click(create)
  expect(await screen.findByText('Enter a valid email address.')).toBeVisible()
  const email = screen.getAllByLabelText('Email of the first administrator')[0]
  if (email) await userEvent.type(email, 'ana@example.com')
  await userEvent.selectOptions(screen.getByLabelText('Type'), 'Clinic')
  await userEvent.click(create)

  expect(await screen.findByText(/“Clínica Sur” is created/)).toBeVisible()
  expect(sent.find(({ to }) => to.startsWith('POST'))).toMatchObject({
    body: {
      name: 'Clínica Sur',
      type: 'CLINIC',
      plan: 'STARTER',
      timeZone: 'Europe/Madrid',
      locale: 'es',
      adminEmail: 'ana@example.com',
    },
    key: expect.any(String) as string,
  })
})

test('the plan changes, and a tenant is suspended only after a confirmation', async () => {
  const sent = start({
    [`PUT /tenant/v1/root/tenants/${TENANT}/plan`]: noContent,
    [`PUT /tenant/v1/root/tenants/${TENANT}/status`]: noContent,
  })
  await userEvent.selectOptions(await screen.findByLabelText('Plan of Gimnasio Norte'), 'Growth')
  await userEvent.click(screen.getByRole('button', { name: 'Suspend Gimnasio Norte' }))
  expect(sent.some(({ to }) => to.endsWith('/status'))).toBe(false)
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Suspend' }))

  const changes = sent.filter(({ to }) => to.startsWith('PUT')).map(({ body }) => body)
  expect(changes).toEqual([{ plan: 'GROWTH' }, { status: 'SUSPENDED' }])
})

test('the first administrator can be invited again, unless there is one', async () => {
  let hasAdmin = false
  start({
    [`POST /tenant/v1/root/tenants/${TENANT}/admin-invitations`]: () =>
      hasAdmin ? problem(409, 'tenant.has-admin') : json({ id: 'i' }, 201),
  })
  await userEvent.click(await screen.findByText('Invite the first administrator again'))
  const row = within(screen.getByRole('listitem'))
  await userEvent.type(row.getByLabelText('Email of the first administrator'), 'ana@example.com')
  await userEvent.click(row.getByRole('button', { name: 'Send invitation' }))
  expect(await row.findByText(/on its way to ana@example.com/)).toBeVisible()
  hasAdmin = true
  await userEvent.click(row.getByRole('button', { name: 'Send invitation' }))
  expect(await row.findByText(/has an administrator/)).toBeVisible()
})

test('an empty platform and one that cannot be read say so', async () => {
  let broken = true
  start({
    'GET /tenant/v1/root/tenants': () =>
      broken ? problem(403, 'platform.forbidden') : json({ items: [], next: null }),
  })
  expect(await screen.findByRole('alert')).toBeVisible()
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('No tenants yet.')).toBeVisible()
})
