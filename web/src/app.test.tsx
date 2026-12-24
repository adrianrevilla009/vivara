import { act, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { UserManager } from 'oidc-client-ts'
import { beforeEach, expect, test, vi } from 'vitest'
import { App } from './app'
import { noSession, open, resumed, user } from './test/app'
import { noContent, problem, item, json, me, stubApi } from './test/fakes'

let manager: UserManager
beforeEach(() => {
  manager = open('/')
  stubApi((request) =>
    request.url.includes('/identity/') ? json(me()) : json({ items: [], next: null }),
  )
})

test('an existing Keycloak session is resumed without a click', async () => {
  resumed(manager)
  render(<App userManager={manager} />)
  expect(await screen.findByRole('heading', { name: 'Hello, Demo' })).toBeVisible()
})

test('without a session the sign-in page leads to Keycloak and back to the same page', async () => {
  const silent = noSession(manager)
  const redirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue(undefined)
  window.history.replaceState(null, '', '/items?q=1')
  render(<App userManager={manager} />)

  await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
  expect(redirect).toHaveBeenCalledWith({ state: '/items?q=1', ui_locales: 'en' })
  expect(silent).toHaveBeenCalledOnce()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('a failed sign-in is reported', async () => {
  noSession(manager)
  vi.spyOn(manager, 'signinRedirect').mockRejectedValue(new Error('unreachable'))
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('button', { name: 'Sign in' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('Signing in did not work')
})

test('navigation, language, theme and sign-out work from the layout', async () => {
  resumed(manager)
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
  resumed(manager)
  let answers = 0
  let release = () => {}
  const held = new Promise<void>((resolve) => (release = resolve))
  stubApi(async (request) => {
    if (request.url.includes('/identity/')) return json(me())
    if (request.url.includes('/tenant/')) return json({ items: [] })
    if (request.url.includes('/notification/')) return noContent()
    if (request.url.includes('/chat/')) return problem(404, 'platform.not-found')
    answers++
    if (answers === 1) return json({ items: [item('Private mat')], next: null })
    if (answers === 2) return json({}, 401)
    await held
    return json({ items: [], next: null })
  })
  window.history.replaceState(null, '', '/items')
  render(<App userManager={manager} />)
  expect(await screen.findByText('Private mat')).toBeVisible()

  noSession(manager)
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
  resumed(manager)
  window.history.replaceState(null, '', '/nowhere')
  render(<App userManager={manager} />)
  await userEvent.click(await screen.findByRole('link', { name: 'Back to home' }))
  expect(await screen.findByRole('heading', { name: 'Hello, Demo' })).toBeVisible()
})
