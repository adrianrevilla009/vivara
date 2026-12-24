import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { App } from '@/app'
import * as files from '@/lib/save-file'
import { open, resumed, TENANT } from '@/test/app'
import { device, noDevice } from '@/test/device'
import { json, me, problem, stubRoutes } from '@/test/fakes'

const SERVICES = [
  'identity',
  'tenant',
  'audit',
  'food-catalog',
  'nutrition',
  'photo-analysis',
  'query-service',
  'billing',
  'booking',
  'notification',
  'video-sessions',
  'chat',
  'training',
  'integration',
]
type Routes = Parameters<typeof stubRoutes>[0]

function start(routes: Routes = {}, agreed = true, path = '/your-data') {
  const data = SERVICES.map((service) => [
    `GET /${service}/v1/me/data`,
    () => json({ service, sections: { things: [{ of: service }] } }),
  ])
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me(agreed)),
    'GET /tenant/v1/me/tenants': () => json({ items: [] }),
    ...(Object.fromEntries(data) as Routes),
    ...routes,
  })
  const saved = vi.spyOn(files, 'saveFile').mockReturnValue()
  const manager = open(path)
  resumed(manager)
  render(<App userManager={manager} />)
  return { sent, saved, manager }
}
const click = async (name: string) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const erasures = (sent: { to: string }[]) =>
  sent.filter(({ to }) => to === 'POST /identity/v1/me/erasure').length

test('one file holds what every service knows', async () => {
  const { saved } = start()
  await click('Download')
  expect(await screen.findByText('The file is ready in your downloads.')).toBeVisible()

  const [name, type, text] = saved.mock.calls[0] ?? []
  expect(name).toMatch(/^vivara-\d{4}-\d\d-\d\d\.json$/)
  expect(type).toBe('application/json')
  const file = JSON.parse(text ?? '') as { parts: Record<string, unknown>; missing: string[] }
  expect(Object.keys(file.parts).sort()).toEqual([...SERVICES].sort())
  expect(file.parts.chat).toEqual({ things: [{ of: 'chat' }] })
  expect(file.missing).toEqual([])
})

test('every service that holds something about people is asked', async () => {
  const contracts = import.meta.glob<string>('../../../contracts/openapi/*/v1.yaml', {
    query: '?raw',
    import: 'default',
  })
  const holders: string[] = []
  for (const [path, read] of Object.entries(contracts)) {
    if ((await read()).includes('/v1/me/data:')) holders.push(path.split('/').at(-2) ?? '')
  }
  expect(holders.sort()).toEqual([...SERVICES].sort())
})

test('a file that lacks something says so, also inside', async () => {
  const { saved } = start({
    'GET /chat/v1/me/data': () => problem(503, 'platform.unavailable'),
    'GET /nutrition/v1/me/data': () => Promise.reject(new TypeError('offline')),
  })
  await click('Download')
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'We could not get: diary and recipes, messages.',
  )
  expect(screen.queryByText('The file is ready in your downloads.')).toBeNull()
  expect(JSON.parse(saved.mock.calls[0]?.[2] ?? '')).toMatchObject({
    missing: ['nutrition', 'chat'],
  })
})

test('a deleted account leaves nothing on the device', async () => {
  const { stored } = await device({ owner: `1 ${TENANT}`, days: {}, changes: [] })
  start({ 'POST /identity/v1/me/erasure': () => new Response(null, { status: 202 }) })
  await userEvent.type(await screen.findByLabelText('Type DELETE to confirm'), 'DELETE')
  expect(stored()).toBeDefined()
  await click('Delete my account')
  await screen.findByRole('heading', { name: 'Your account is deleted' })
  expect(stored()).toBeUndefined()
  noDevice()
})

test('an account is only deleted after typing the word, and then the person is signed out', async () => {
  const { sent, manager } = start({
    'POST /identity/v1/me/erasure': () => new Response(null, { status: 202 }),
  })
  const field = await screen.findByLabelText('Type DELETE to confirm')
  await userEvent.type(field, 'delete')
  await click('Delete my account')
  expect(await screen.findByText('Type DELETE exactly like this.')).toBeVisible()
  expect(erasures(sent)).toBe(0)

  await userEvent.clear(field)
  await userEvent.type(field, 'DELETE')
  await click('Delete my account')
  expect(await screen.findByRole('heading', { name: 'Your account is deleted' })).toBeVisible()
  expect(erasures(sent)).toBe(1)

  const leave = vi.spyOn(manager, 'removeUser')
  await click('Close')
  await waitFor(() => {
    expect(leave).toHaveBeenCalled()
  })
})

test('an old login has to be renewed before the account can go', async () => {
  const { manager } = start({
    'POST /identity/v1/me/erasure': () => problem(403, 'identity.login-too-old'),
  })
  const redirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue(undefined)
  await userEvent.type(await screen.findByLabelText('Type DELETE to confirm'), 'DELETE')
  await click('Delete my account')
  expect(await screen.findByRole('alert')).toHaveTextContent('Sign in again first')
  await click('Sign in again')
  expect(redirect).toHaveBeenCalledWith({ state: '/your-data', prompt: 'login', ui_locales: 'en' })
})

test('whoever does not agree to the terms can still leave', async () => {
  start({}, false, '/')
  await userEvent.click(await screen.findByRole('link', { name: 'Your data' }))
  expect(await screen.findByRole('button', { name: 'Delete my account' })).toBeVisible()
})
