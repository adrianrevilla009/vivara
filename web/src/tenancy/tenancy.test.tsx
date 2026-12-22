import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { App } from '@/app'
import { noSession, open, resumed, TENANT } from '@/test/app'
import { json, me, noContent, problem, stubRoutes } from '@/test/fakes'

const OTHER = '0193e0a0-0000-7000-8000-000000000002'
const north = { id: TENANT, name: 'Gimnasio Norte', type: 'GYM', role: 'ADMIN' }
const south = { id: OTHER, name: 'Clínica Sur', type: 'CLINIC', role: 'CLIENT' }

/** An API and a Keycloak that agree on the active tenant. */
function start(path: string, tenants: object[], active?: string) {
  const state = { active, refuse: false }
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me()),
    'GET /tenant/v1/me/tenants': () => json({ items: tenants }),
    'PUT /tenant/v1/me/active-tenant': (body) => {
      if (state.refuse) return problem(503, 'platform.unavailable')
      state.active = (body as { tenantId: string }).tenantId
      return noContent()
    },
    'GET /reference/v1/items': () => json({ items: [], next: null }),
    'POST /tenant/v1/invitations/accept': (body) =>
      (body as { token: string }).token === 'secret-1'
        ? json({ tenantId: OTHER, tenantName: 'Clínica Sur', role: 'CLIENT' })
        : problem(422, 'tenant.invitation-invalid'),
  })
  const manager = open(path)
  const renew = resumed(manager, () => (state.active ? { tid: state.active } : {}))
  render(<App userManager={manager} />)
  return { sent, state, renew, manager }
}
const home = () => screen.findByRole('heading', { name: 'Hello, Demo' })

test('the header names the tenant, and switching renews the token and loads everything again', async () => {
  const { sent, renew } = start('/items', [north, south], TENANT)
  await userEvent.click(await screen.findByRole('button', { name: /Gimnasio Norte/ }))
  const before = sent.filter(({ to }) => to === 'GET /reference/v1/items').length
  await userEvent.click(await screen.findByRole('menuitemradio', { name: /Clínica Sur/ }))

  expect(await screen.findByRole('button', { name: /Clínica Sur/ })).toBeVisible()
  expect(renew).toHaveBeenCalledTimes(2)
  expect(sent).toContainEqual({
    to: 'PUT /tenant/v1/me/active-tenant',
    body: { tenantId: OTHER },
    key: null,
  })
  await waitFor(() => {
    expect(sent.filter(({ to }) => to === 'GET /reference/v1/items').length).toBeGreaterThan(before)
  })
})

test('the only tenant is chosen without asking', async () => {
  const { sent } = start('/', [north])
  expect(await home()).toBeVisible()
  expect(sent.filter(({ to }) => to.endsWith('active-tenant'))).toHaveLength(1)
})

test('a tenant that cannot be chosen says so and can be tried again', async () => {
  const { state } = start('/', [north, south])
  state.refuse = true
  await userEvent.click(await screen.findByRole('button', { name: /Clínica Sur/ }))
  expect(await screen.findByRole('alert')).toHaveTextContent('try again in a minute')
  state.refuse = false
  await userEvent.click(screen.getByRole('button', { name: /Clínica Sur/ }))
  expect(await home()).toBeVisible()
})

test('somebody without a tenant learns how to get into one', async () => {
  start('/', [])
  expect(await screen.findByRole('heading', { name: /not in a centre yet/ })).toBeVisible()
})

test('an invitation is accepted on request, and its secret leaves the address', async () => {
  const { sent } = start('/join#secret-1', [north, south], TENANT)
  const accept = await screen.findByRole('button', { name: 'Accept invitation' })
  await waitFor(() => {
    expect(window.location.href).not.toContain('secret-1')
  })
  expect(sent.some(({ to }) => to.endsWith('/accept'))).toBe(false)

  await userEvent.click(accept)
  expect(await home()).toBeVisible()
  expect(screen.getByRole('button', { name: /Clínica Sur/ })).toBeVisible()
})

test('after an accepted invitation only the switch is tried again', async () => {
  const { sent, state } = start('/join#secret-1', [north, south], TENANT)
  state.refuse = true
  await userEvent.click(await screen.findByRole('button', { name: 'Accept invitation' }))
  expect(await screen.findByRole('alert')).toBeVisible()
  state.refuse = false
  await userEvent.click(screen.getByRole('button', { name: 'Accept invitation' }))
  expect(await home()).toBeVisible()
  expect(sent.filter(({ to }) => to.endsWith('/accept'))).toHaveLength(1)
})

test('an invitation that is not valid any more, or a link without one, says so', async () => {
  start('/join#old', [north], TENANT)
  await userEvent.click(await screen.findByRole('button', { name: 'Accept invitation' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Ask your centre for a new one')
})

test('a link without its secret says so', async () => {
  start('/join', [north], TENANT)
  expect(await screen.findByText(/link is incomplete/)).toBeVisible()
})

test('the secret of an invitation survives the login', async () => {
  const manager = open('/join#secret-1')
  noSession(manager)
  const redirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue(undefined)
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
  expect(redirect).toHaveBeenCalledWith({ state: '/join#secret-1', ui_locales: 'en' })
})

test('nobody gets in without the required consents, and optional ones start as a no', async () => {
  let agreed = false
  const decided: unknown[] = []
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me(agreed)),
    'PUT /identity/v1/me/consents/TERMS': (body) => (decided.push(body), noContent()),
    'PUT /identity/v1/me/consents/PRIVACY_POLICY': () => ((agreed = true), noContent()),
  })
  const manager = open('/')
  resumed(manager)
  render(<App userManager={manager} />)

  await userEvent.click(await screen.findByRole('checkbox', { name: /Terms of use/ }))
  expect(screen.getByRole('checkbox', { name: /Health data/ })).not.toBeChecked()
  await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
  expect(await screen.findByText(/cannot be used without/)).toBeVisible()
  expect(decided).toEqual([])

  await userEvent.click(screen.getByRole('checkbox', { name: /Privacy policy/ }))
  await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
  expect(await home()).toBeVisible()
  expect(decided).toEqual([{ version: 1, granted: true }])
  expect(sent.some(({ to }) => /HEALTH_DATA|MARKETING/.test(to))).toBe(false)
})

test('an optional consent can be given later; a required one cannot be taken back', async () => {
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me()),
    'PUT /identity/v1/me/consents/MARKETING': noContent,
  })
  const manager = open('/consents')
  resumed(manager)
  render(<App userManager={manager} />)
  await screen.findByRole('heading', { name: 'Privacy and consents' })
  const main = within(screen.getByRole('main'))

  expect(await main.findByRole('checkbox', { name: /Terms of use/ })).toBeDisabled()
  await userEvent.click(main.getByRole('checkbox', { name: /News and offers/ }))
  expect(await main.findByText('Saved.')).toBeVisible()
  expect(sent).toContainEqual({
    to: 'PUT /identity/v1/me/consents/MARKETING',
    body: { version: 1, granted: true },
    key: null,
  })
})

test('when the person cannot be loaded, the app says so and tries again', async () => {
  let broken = true
  stubRoutes({
    'PUT /identity/v1/me': () => (broken ? problem(500, 'platform.internal') : json(me())),
  })
  const manager = open('/')
  resumed(manager)
  render(<App userManager={manager} />)
  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await home()).toBeVisible()
})

test('a switch in another tab arrives with the next token and leaves nothing behind', async () => {
  const { sent, state, manager } = start('/items', [north, south], TENANT)
  await userEvent.type(await screen.findByLabelText('Name'), 'For Norte')
  await screen.findByRole('button', { name: /Gimnasio Norte/ })
  const loads = () => sent.filter(({ to }) => to === 'GET /reference/v1/items').length
  const before = loads()

  state.active = OTHER
  await act(() => manager.signinSilent())
  expect(await screen.findByRole('button', { name: /Clínica Sur/ })).toBeVisible()
  expect(await screen.findByLabelText('Name')).toHaveValue('')
  await waitFor(() => {
    expect(loads()).toBeGreaterThan(before)
  })
})

test('a switch whose token is not renewed counts as failed', async () => {
  const { renew } = start('/', [north, south])
  await screen.findByRole('button', { name: /Clínica Sur/ })
  renew.mockRejectedValueOnce(new Error('unreachable'))
  await userEvent.click(screen.getByRole('button', { name: /Clínica Sur/ }))
  expect(await screen.findByRole('alert')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: /Clínica Sur/ }))
  expect(await home()).toBeVisible()
})

test('an older text than the current one is never recorded as the current one', async () => {
  const outdated = me(false)
  const sent = stubRoutes({
    'PUT /identity/v1/me': () =>
      json({ ...outdated, consents: outdated.consents.map((c) => ({ ...c, currentVersion: 2 })) }),
    'PUT /identity/v1/me/consents/TERMS': () => problem(409, 'identity.outdated-text'),
  })
  const manager = open('/')
  resumed(manager)
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('checkbox', { name: /Terms of use/ }))
  await userEvent.click(screen.getByRole('checkbox', { name: /Privacy policy/ }))
  await userEvent.click(screen.getByRole('button', { name: 'Continue' }))
  expect(await screen.findByText(/Reload the page/)).toBeVisible()
  expect(sent.at(1)?.body).toEqual({ version: 1, granted: true })
})
