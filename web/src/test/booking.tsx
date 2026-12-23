import { render } from '@testing-library/react'
import { App } from '@/app'
import type { GymClass } from '@/api/client'
import { open, resumed, TENANT } from './app'
import { json, me, noContent, stubRoutes } from './fakes'

/** Whom the token names. */
export const PERSON = '1'
export const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const HOUR = 3_600_000
export const inHours = (hours: number) => new Date(Date.now() + hours * HOUR).toISOString()

export const gymClass = (change: Partial<GymClass> = {}): GymClass => ({
  id: uuid(1),
  name: 'Yoga',
  place: 'North',
  timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  instructor: 'Ana',
  startsAt: inHours(20),
  endsAt: inHours(21),
  opensAt: inHours(-24),
  status: 'SCHEDULED',
  capacity: 10,
  taken: 8,
  waiting: 0,
  waitlist: 5,
  credits: 0,
  booking: null,
  ...change,
})

export const booking = (change: Partial<NonNullable<GymClass['booking']>> = {}) => ({
  id: uuid(2),
  status: 'BOOKED' as const,
  code: 'K7MP-2XQT',
  freeUntil: inHours(8),
  ...change,
})

export const member = (n: number, name: string | null) => ({
  id: uuid(100 + n),
  personId: uuid(200 + n),
  name,
  email: `person${n}@vivara.example`,
  role: 'CLIENT',
  joinedAt: '2026-12-01T10:30:00Z',
})

type Routes = Parameters<typeof stubRoutes>[0]

/** Opens a page for somebody with these permissions; returns what was sent to change something. */
export function start(path: string, routes: Routes, perms: string[] = []) {
  const sent = stubRoutes({
    'PUT /identity/v1/me': () => json(me()),
    'GET /tenant/v1/me/tenants': () => json({ items: [] }),
    'PUT /notification/v1/me/contact': noContent,
    ...routes,
  })
  const manager = open(path)
  resumed(manager, () => ({ tid: TENANT, perms }))
  render(<App userManager={manager} />)
  return {
    manager,
    /** The queries of what was read. */
    asked: (to: string) =>
      sent.filter((one) => one.to === to).map(({ query }) => new URLSearchParams(query)),
    introduced: () => sent.filter(({ to }) => to.endsWith('/me/contact')),
    sent: () => sent.filter(({ to }) => !to.startsWith('GET') && !/\/v1\/me(\/contact)?$/.test(to)),
  }
}
