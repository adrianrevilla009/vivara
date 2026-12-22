import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { User, type UserManager } from 'oidc-client-ts'
import { beforeEach, expect, test, vi } from 'vitest'
import { App } from './app'
import { createUserManager } from './auth/session'
import { item, json, stubApi } from './test/fakes'

const user = () =>
  new User({
    access_token: 'token-1',
    token_type: 'Bearer',
    expires_at: Date.now() / 1000 + 300,
    profile: {
      iss: 'x',
      aud: 'x',
      exp: 0,
      iat: 0,
      sub: '1',
      name: 'Demo Owner',
      given_name: 'Demo',
      email: 'demo@vivara.example',
    },
  })

let manager: UserManager
beforeEach(() => {
  manager = createUserManager({ issuer: 'https://id.example', clientId: 'web' })
  window.history.replaceState(null, '', '/')
  stubApi(() => json({ items: [], next: null }))
})

const resumed = () =>
  vi.spyOn(manager, 'signinSilent').mockImplementation(async () => {
    await manager.storeUser(user())
    await manager.events.load(user())
    return user()
  })
const noSession = () =>
  vi.spyOn(manager, 'signinSilent').mockRejectedValue(new Error('login_required'))

test('an existing Keycloak session is resumed without a click', async () => {
  resumed()
  render(<App userManager={manager} />)
  expect(await screen.findByRole('heading', { name: 'Hello, Demo' })).toBeVisible()
})

test('without a session the sign-in page leads to Keycloak and back to the same page', async () => {
  const silent = noSession()
  const redirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue(undefined)
  window.history.replaceState(null, '', '/items?q=1')
  render(<App userManager={manager} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
  expect(redirect).toHaveBeenCalledWith({ state: '/items?q=1', ui_locales: 'en' })
  expect(silent).toHaveBeenCalledOnce()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('a failed sign-in is reported', async () => {
  noSession()
  vi.spyOn(manager, 'signinRedirect').mockRejectedValue(new Error('unreachable'))
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Signing in did not work')
})

test('navigation, language, theme and sign-out work from the layout', async () => {
  resumed()
  const signOut = vi.spyOn(manager, 'signoutRedirect').mockResolvedValue(undefined)
  render(<App userManager={manager} />)

  await userEvent.click(await screen.findByRole('link', { name: 'Items' }))
  expect(await screen.findByRole('heading', { name: 'Items', level: 1 })).toBeVisible()
  expect(document.title).toBe('Items · Vivara')

  await userEvent.click(screen.getByRole('button', { name: 'Language' }))
  await userEvent.click(await screen.findByRole('menuitemradio', { name: 'Español' }))
  expect(await screen.findByRole('heading', { name: 'Artículos', level: 1 })).toBeVisible()
  expect(document.documentElement.lang).toBe('es')

  await userEvent.click(screen.getByRole('button', { name: 'Tema' }))
  await userEvent.click(await screen.findByRole('menuitemradio', { name: 'Oscuro' }))
  expect(document.documentElement).toHaveClass('dark')

  await userEvent.click(screen.getByRole('button', { name: 'Cuenta de Demo Owner' }))
  await userEvent.click(await screen.findByRole('menuitem', { name: 'Cerrar sesión' }))
  expect(signOut).toHaveBeenCalledOnce()
})

test('an ended session leads back to the sign-in page and takes its data along', async () => {
  resumed()
  let answers = 0
  let release = () => {}
  const held = new Promise<void>((resolve) => (release = resolve))
  stubApi(async () => {
    answers++
    if (answers === 1) return json({ items: [item('Private mat')], next: null })
    if (answers === 2) return json({}, 401)
    await held
    return json({ items: [], next: null })
  })
  window.history.replaceState(null, '', '/items')
  render(<App userManager={manager} />)
  expect(await screen.findByText('Private mat')).toBeVisible()

  noSession()
  await userEvent.click(screen.getByRole('link', { name: 'Home' }))
  await userEvent.click(screen.getByRole('link', { name: 'Items' }))
  expect(await screen.findByRole('button', { name: 'Sign in' })).toBeVisible()

  // The next person signs in on the same page: nothing of the last one may flash up.
  await act(() => manager.events.load(user()))
  expect(await screen.findByRole('status', { name: 'Loading…' })).toBeVisible()
  expect(screen.queryByText('Private mat')).toBeNull()
  release()
  expect(await screen.findByText(/No items yet/)).toBeVisible()
})

test('an unknown address says so and leads home', async () => {
  resumed()
  window.history.replaceState(null, '', '/nowhere')
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('link', { name: 'Back to home' }))
  expect(await screen.findByRole('heading', { name: 'Hello, Demo' })).toBeVisible()
})
