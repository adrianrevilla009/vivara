import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { App } from '@/app'
import { open, resumed, TENANT } from '@/test/app'
import { json, me, noContent, problem, stubRoutes } from '@/test/fakes'

const ME = '0194d3f0-0000-7000-8000-000000000001'
const EVA = '0194d3f0-0000-7000-8000-000000000002'
const INVITATION = '0194d3f0-0000-7000-8000-000000000003'
const joinedAt = '2026-12-01T10:30:00Z'

function start(perms: string[], routes: Parameters<typeof stubRoutes>[0] = {}) {
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me()),
    'GET /tenant/v1/me/tenants': () => json({ items: [] }),
    'GET /tenant/v1/tenant': () =>
      json({
        me: { memberId: ME, role: 'ADMIN', permissions: perms },
        staff: { used: 2, limit: 5 },
        clients: { used: 7, limit: null },
      }),
    'GET /tenant/v1/members': () =>
      json({
        items: [
          { id: ME, name: 'Demo Owner', email: 'demo@vivara.example', role: 'ADMIN', joinedAt },
          { id: EVA, name: null, email: 'eva@example.com', role: 'COACH', joinedAt },
        ],
        next: null,
      }),
    'GET /tenant/v1/invitations': () =>
      json({
        items: [
          {
            id: INVITATION,
            email: 'leo@example.com',
            role: 'COACH',
            expiresAt: '2026-12-29T10:00:00Z',
          },
        ],
        next: null,
      }),
    ...routes,
  })
  const manager = open('/members')
  resumed(manager, () => ({ tid: TENANT, perms }))
  render(<App userManager={manager} />)
  return sent
}
const admin = ['members:read', 'members:invite', 'members:manage']
const invite = async (email: string) => {
  await userEvent.type(await screen.findByLabelText('Email address'), email)
  await userEvent.click(screen.getByRole('button', { name: 'Send invitation' }))
}

test('shows who belongs to the tenant, who is invited and how full the plan is', async () => {
  start(admin)
  expect(await screen.findByText('eva@example.com', { selector: '.font-medium' })).toBeVisible()
  expect(await screen.findByText('2 of 5')).toBeVisible()
  expect(screen.getByText('7')).toBeVisible()
  expect(screen.getByText('leo@example.com')).toBeVisible()
  expect(screen.getByText(/valid until .*2026/)).toBeVisible()
  // Nobody locks themselves out by accident.
  expect(screen.queryByRole('button', { name: 'Remove Demo Owner' })).toBeNull()
})

test('an invitation is checked, sent once per attempt and confirmed', async () => {
  let answers = 0
  const sent = start(admin, {
    'POST /tenant/v1/invitations': () => {
      if (++answers === 1) throw new TypeError('connection lost')
      return json({ id: INVITATION }, 201)
    },
  })
  await invite('nobody')
  expect(await screen.findByText('Enter a valid email address.')).toBeVisible()

  await userEvent.clear(screen.getByLabelText('Email address'))
  await userEvent.selectOptions(screen.getByLabelText('Role'), 'Coach')
  await invite('ana@example.com')
  expect(
    await screen.findByText(/on its way to ana@example.com/, {}, { timeout: 3000 }),
  ).toBeVisible()
  const posts = sent.filter(({ to }) => to.startsWith('POST'))
  expect(posts.map(({ body }) => body)).toEqual([
    { email: 'ana@example.com', role: 'COACH' },
    { email: 'ana@example.com', role: 'COACH' },
  ])
  expect(posts[0]?.key).toBeTruthy()
  expect(posts[1]?.key).toBe(posts[0]?.key)
})

test('a refused invitation says why and keeps the input', async () => {
  start(admin, {
    'POST /tenant/v1/invitations': () => problem(409, 'tenant.limit-reached'),
  })
  await invite('ana@example.com')
  expect(await screen.findByText(/no room for more people/)).toBeVisible()
  expect(screen.getByLabelText('Email address')).toHaveValue('ana@example.com')
})

test('roles change, and people are removed only after a confirmation', async () => {
  const sent = start(admin, {
    [`PUT /tenant/v1/members/${EVA}/role`]: noContent,
    [`DELETE /tenant/v1/members/${EVA}`]: () => problem(409, 'tenant.last-admin'),
    [`DELETE /tenant/v1/invitations/${INVITATION}`]: noContent,
  })
  await userEvent.selectOptions(await screen.findByLabelText('Role of eva@example.com'), 'Client')
  expect(sent).toContainEqual({
    to: `PUT /tenant/v1/members/${EVA}/role`,
    body: { role: 'CLIENT' },
    key: null,
  })

  const removals = () => sent.filter(({ to }) => to.startsWith('DELETE'))
  await userEvent.click(screen.getByRole('button', { name: 'Remove eva@example.com' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Cancel' }))
  expect(removals()).toEqual([])
  await userEvent.click(screen.getByRole('button', { name: 'Remove eva@example.com' }))
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name: 'Remove' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('at least one administrator')

  await userEvent.click(screen.getByRole('button', { name: /Revoke the invitation of leo/ }))
  expect(removals().at(-1)?.to).toBe(`DELETE /tenant/v1/invitations/${INVITATION}`)
})

test('the front desk invites clients only and changes nobody', async () => {
  start(['members:read', 'members:invite'])
  const role = await screen.findByLabelText('Role')
  expect(within(role).getAllByRole('option')).toHaveLength(1)
  expect(await screen.findByText('leo@example.com')).toBeVisible()
  expect(screen.queryByRole('button', { name: /^Remove|^Revoke/ })).toBeNull()
})

test('without the permission there is neither a link nor a list', async () => {
  const sent = start([])
  expect(await screen.findByText(/may not do this/)).toBeVisible()
  expect(screen.queryByRole('link', { name: 'People' })).toBeNull()
  expect(sent.some(({ to }) => to.endsWith('/members'))).toBe(false)
})

test('lists continue on request, and a failed one can be tried again', async () => {
  let broken = true
  let pages = 0
  start(admin, {
    'GET /tenant/v1/members': () => {
      if (broken) return problem(503, 'platform.unavailable')
      const n = String(++pages)
      return json({
        items: [
          { id: `m${n}`, name: `Person ${n}`, email: 'p@x.example', role: 'CLIENT', joinedAt },
        ],
        next: pages === 1 ? 'c' : null,
      })
    },
  })
  expect(await screen.findByRole('alert')).toHaveTextContent('try again in a minute')
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('Person 1')).toBeVisible()
  await userEvent.click(screen.getByRole('button', { name: 'Show more' }))
  expect(await screen.findByText('Person 2')).toBeVisible()
})
