import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import type { GymClass } from '@/api/client'
import { json, noContent, problem } from '@/test/fakes'
import { booking, gymClass, inHours, member, start, uuid } from '@/test/booking'

const LIST = 'GET /booking/v1/classes'
const MINE = 'GET /booking/v1/bookings'
const BOOK = `POST /booking/v1/classes/${uuid(1)}/bookings`
const created = () => json({ id: uuid(2) }, 201)
const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const confirm = async (name: string) => {
  const dialog = within(await screen.findByRole('alertdialog'))
  await userEvent.click(dialog.getByRole('button', { name }))
}

test('a class is booked from the timetable, with one key, and shows the code', async () => {
  let now: GymClass = gymClass()
  let lost = true
  const { sent } = start('/timetable', {
    [LIST]: () => json({ items: [now] }),
    [BOOK]: () => {
      now = gymClass({ taken: 9, booking: booking() })
      if (!lost) return created()
      lost = false
      throw new TypeError('Failed to fetch')
    },
  })

  expect(await screen.findByText('2 places left')).toBeVisible()
  expect(screen.getByText('North · Ana')).toBeVisible()
  await click('Book Yoga')
  expect(await screen.findByText('K7MP-2XQT', undefined, { timeout: 5000 })).toBeVisible()
  expect(sent()).toHaveLength(2)
  expect(sent()[0]?.key).toBe(sent()[1]?.key)
})

test('each state of a class says what it is and offers only what is possible', async () => {
  const classes = [
    gymClass({ id: uuid(1), name: 'Full', taken: 10, waiting: 2 }),
    gymClass({ id: uuid(3), name: 'Overfull', taken: 10, waiting: 5 }),
    gymClass({ id: uuid(4), name: 'Later', opensAt: inHours(2) }),
    gymClass({ id: uuid(5), name: 'Off', status: 'CANCELLED' }),
    gymClass({ id: uuid(6), name: 'Running', startsAt: inHours(-0.5) }),
    gymClass({ id: uuid(7), name: 'Again', booking: booking({ status: 'CANCELLED' }) }),
    gymClass({ id: uuid(8), name: 'Small', capacity: 1, taken: 1, waitlist: 0 }),
  ]
  start('/timetable/2026-12-24', { [LIST]: () => json({ items: classes }) })

  expect(await screen.findByText('Full, 2 on the waitlist')).toBeVisible()
  expect(screen.getByText('Full, 5 on the waitlist')).toBeVisible()
  expect(screen.getByText(/^Booking opens/)).toBeVisible()
  expect(screen.getByText('Called off')).toBeVisible()
  expect(screen.getByText('Started')).toBeVisible()
  const actions = screen.getAllByRole('button', { name: /^(Book|Join|Cancel|Leave) / })
  expect(actions.map((button) => button.getAttribute('aria-label'))).toEqual([
    'Join the waitlist of Full',
    'Book Again',
  ])
})

test.each([
  ['2026-12-24', 24],
  // The clocks change here: these days have 23 and 25 hours.
  ['2027-03-28', 23],
  ['2026-10-25', 25],
])('the timetable of %s goes from midnight to midnight here', async (day, hours) => {
  const { asked } = start(`/timetable/${day}`, { [LIST]: () => json({ items: [] }) })
  await vi.waitFor(() => {
    expect(asked(LIST).length).toBeGreaterThan(0)
  })
  const [from, to] = ['from', 'to'].map((name) => new Date(asked(LIST)[0]?.get(name) ?? ''))
  expect(from).toEqual(new Date(`${day}T00:00:00`))
  expect((Number(to) - Number(from)) / 3_600_000).toBe(hours)
})

test('a refused booking says why', async () => {
  start('/timetable', {
    [LIST]: () => json({ items: [gymClass()] }),
    [BOOK]: () => problem(409, 'booking.barred'),
  })
  await click('Book Yoga')
  expect(await screen.findByRole('alert')).toHaveTextContent(/^Booking is paused/)
})

test('my classes are cancelled after a warning that fits the hour', async () => {
  let all = [
    gymClass({ name: 'Soon', booking: booking({ freeUntil: inHours(-1) }) }),
    gymClass({ id: uuid(3), name: 'Wait', booking: booking({ id: uuid(4), status: 'WAITING' }) }),
    gymClass({
      id: uuid(5),
      name: 'Past',
      startsAt: inHours(-30),
      endsAt: inHours(-29),
      booking: booking({ id: uuid(6), status: 'MISSED' }),
    }),
  ]
  const { sent } = start('/bookings', {
    [MINE]: () => json({ items: all }),
    [`DELETE /booking/v1/bookings/${uuid(2)}`]: () => {
      all = all.slice(1)
      return noContent()
    },
    [`DELETE /booking/v1/bookings/${uuid(4)}`]: () => {
      all = all.slice(1)
      return noContent()
    },
  })

  const past = within(await screen.findByRole('region', { name: 'Before and cancelled' }))
  expect(past.getByText('Missed')).toBeVisible()
  expect(past.queryByRole('button')).toBeNull()
  await click('Cancel booking of Soon')
  expect(await screen.findByText(/now counts like a missed class/)).toBeVisible()
  await confirm('Cancel booking')
  await vi.waitFor(() => {
    expect(screen.queryByText('Soon')).toBeNull()
  })
  await click('Leave the waitlist of Wait')
  await confirm('Leave the waitlist')
  expect(await screen.findByText('You have no classes ahead.')).toBeVisible()
  expect(sent()).toHaveLength(2)
})

test('the calendar file is downloaded', async () => {
  const names: string[] = []
  vi.stubGlobal(
    'URL',
    Object.assign(URL, { createObjectURL: () => 'blob:x', revokeObjectURL: vi.fn() }),
  )
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    names.push(this.download)
  })
  start('/bookings', {
    [MINE]: () => json({ items: [gymClass({ booking: booking() })] }),
    'GET /booking/v1/bookings/calendar': () =>
      new Response('BEGIN:VCALENDAR', { headers: { 'Content-Type': 'text/calendar' } }),
  })
  await click('Download for my calendar')
  await vi.waitFor(() => {
    expect(names).toEqual(['vivara.ics'])
  })
})

const CLASS = `/booking/v1/classes/${uuid(1)}`
const staff = ['bookings:manage', 'classes:manage', 'members:read']
const row = (n: number, status: string) => ({
  id: uuid(10 + n),
  personId: uuid(200 + n),
  status,
  bookedAt: '2026-12-01T10:30:00Z',
})

test('staff check people in by code and by name, and add somebody', async () => {
  let list = [row(1, 'BOOKED'), row(2, 'WAITING'), row(3, 'ATTENDED')]
  const people = [member(1, 'Eva'), member(2, null)]
  const { sent, asked } = start(
    `/classes/${uuid(1)}`,
    {
      [`GET ${CLASS}`]: () => json(gymClass()),
      [`GET ${CLASS}/list`]: () => json({ items: list }),
      'GET /tenant/v1/members': () => json({ items: people, next: null }),
      'POST /booking/v1/check-ins': () =>
        json({ bookingId: uuid(11), personId: uuid(201), classId: uuid(1) }),
      [`POST /booking/v1/list-entries/${uuid(11)}/attendance`]: () => {
        list = [row(1, 'ATTENDED'), ...list.slice(1)]
        return noContent()
      },
      [`DELETE /booking/v1/list-entries/${uuid(12)}`]: noContent,
      [`POST ${CLASS}/list`]: created,
      [`POST ${CLASS}/cancellation`]: noContent,
    },
    staff,
  )

  expect(await screen.findByText('Eva')).toBeVisible()
  expect(screen.getByText('person2@vivara.example')).toBeVisible()
  expect(screen.getByText('Somebody who left')).toBeVisible()
  expect(asked('GET /tenant/v1/members')[0]?.getAll('person').sort()).toEqual(
    [201, 202, 203].map(uuid),
  )
  await click('Check in')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('Code of the person'), 'k7mp2xqt')
  await click('Check in')
  expect(await screen.findByText('Eva is checked in.')).toBeVisible()
  await click('Eva is here')
  await vi.waitFor(() => {
    expect(screen.queryByRole('button', { name: 'Eva is here' })).toBeNull()
  })
  await click('Remove person2@vivara.example')
  await confirm('Remove')
  await userEvent.type(screen.getByLabelText('Add somebody by name or email'), 'ev')
  await click(/^Eva ?person1/)
  await click('Call the class off')
  await confirm('Call the class off')
  await vi.waitFor(() => {
    expect(sent().map(({ to, body }) => [to.split('/v1/')[1], body])).toEqual([
      ['check-ins', { code: 'k7mp2xqt' }],
      [`list-entries/${uuid(11)}/attendance`, undefined],
      [`list-entries/${uuid(12)}`, undefined],
      [`classes/${uuid(1)}/list`, { personId: uuid(201) }],
      [`classes/${uuid(1)}/cancellation`, undefined],
    ])
  })
})

test('the list of a class that has started can be closed, not called off', async () => {
  const { sent } = start(
    `/classes/${uuid(1)}`,
    {
      [`GET ${CLASS}`]: () => json(gymClass({ startsAt: inHours(-1), endsAt: inHours(-0.1) })),
      [`GET ${CLASS}/list`]: () => json({ items: [row(1, 'BOOKED')] }),
      'GET /tenant/v1/members': () => json({ items: [member(1, 'Eva')], next: null }),
      [`POST ${CLASS}/completion`]: noContent,
    },
    staff,
  )
  await click('Close the list')
  await confirm('Close the list')
  expect(screen.queryByRole('button', { name: 'Call the class off' })).toBeNull()
  expect(screen.queryByRole('button', { name: 'Remove Eva' })).toBeNull()
  expect(sent()).toHaveLength(1)
})

test('clients see neither the list nor the planning', async () => {
  start(`/classes/${uuid(1)}`, {})
  expect(await screen.findByText('You may not do this in this centre.')).toBeVisible()
  expect(screen.queryByRole('link', { name: 'Planning' })).toBeNull()
})
