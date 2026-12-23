import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { json, noContent } from '@/test/fakes'
import { member, start, uuid } from '@/test/booking'

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const fill = async (
  label: string,
  text: string,
  within_ = screen as Pick<typeof screen, 'getByLabelText'>,
) => {
  const field = within_.getByLabelText(label)
  await userEvent.clear(field)
  await userEvent.type(field, text)
}
const created = () => json({ id: uuid(50) }, 201)
const items = (...all: unknown[]) => json({ items: all })
const manager = ['classes:manage', 'bookings:manage', 'members:read']
const place = {
  id: uuid(1),
  name: 'North',
  timeZone: 'Europe/Madrid',
  rooms: [{ id: uuid(2), name: 'Room 1', capacity: 20 }],
  closedDays: ['2026-12-25'],
}
const type = {
  id: uuid(3),
  name: 'Yoga',
  minutes: 60,
  capacity: 15,
  opensHoursBefore: 168,
  cancelHoursBefore: 12,
  waitlist: 5,
  credits: 0,
}
const POLICY = 'GET /booking/v1/policy'
const PLACES = 'GET /booking/v1/locations'
const TYPES = 'GET /booking/v1/class-types'
const WEEKLY = 'GET /booking/v1/weekly-classes'

test('a class is planned for every week, and once', async () => {
  const { sent, asked } = start(
    '/planning',
    {
      [PLACES]: () => items(place),
      [TYPES]: () => items(type),
      [WEEKLY]: () => items(),
      'GET /tenant/v1/members': () => json({ items: [member(1, null)], next: null }),
      'POST /booking/v1/weekly-classes': created,
      'POST /booking/v1/classes': created,
    },
    manager,
  )

  await click('Plan')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await fill('Time at the place', '18:00')
  await fill('First day', '2026-12-30')
  await fill('Last day (optional)', '2026-12-29')
  await click('Plan')
  expect(await screen.findByText('It is before the first day.')).toBeVisible()
  await fill('Last day (optional)', '2027-06-30')
  await userEvent.type(screen.getByLabelText(/^Instructor/), 'person1')
  await click(/^person1@/)
  expect(asked('GET /tenant/v1/members').at(-1)?.get('q')).toBe('person1')
  await click('Plan')
  expect(await screen.findByText('Saved.')).toBeVisible()

  await userEvent.selectOptions(screen.getByLabelText('Repeat'), 'Once')
  await click('Choose somebody else')
  await fill('Time at the place', '09:30')
  await click('Plan')
  await vi.waitFor(() => {
    expect(sent().map(({ body }) => body)).toEqual([
      {
        typeId: type.id,
        roomId: uuid(2),
        time: '18:00',
        instructor: { personId: uuid(201), name: 'person1' },
        day: 'WEDNESDAY',
        from: '2026-12-30',
        until: '2027-06-30',
      },
      { typeId: type.id, roomId: uuid(2), time: '09:30', date: '2026-12-30' },
    ])
  })
})

test('the weekly plan is in order and a class of it can be ended', async () => {
  const weekly = {
    id: uuid(4),
    name: 'Yoga',
    place: 'North',
    room: 'Room 1',
    instructor: null,
    day: 'FRIDAY',
    time: '18:00',
    from: '2026-12-01',
    until: '2027-06-30',
  }
  const { sent } = start(
    '/planning',
    {
      [PLACES]: () => items(),
      [TYPES]: () => items(),
      [WEEKLY]: () =>
        items(weekly, { ...weekly, id: uuid(5), name: 'Spin', day: 'MONDAY', until: null }),
      [`DELETE /booking/v1/weekly-classes/${uuid(5)}`]: noContent,
    },
    manager,
  )
  const list = within(await screen.findByRole('region', { name: 'Every week' }))
  expect(list.getAllByRole('listitem').map((row) => row.textContent)).toEqual([
    expect.stringMatching(/^SpinMonday 18:00.*Since/),
    expect.stringMatching(/^YogaFriday 18:00.*From .* to /),
  ])
  expect(screen.getByText('First add a place with a room and a type of class.')).toBeVisible()
  await click('End Spin, Monday 18:00')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'End' }),
  )
  expect(sent()).toHaveLength(1)
})

test('places, rooms, closed days, types and rules are set up', async () => {
  const { sent } = start(
    '/planning/setup',
    {
      [PLACES]: () => items(place),
      [TYPES]: () => items(type),
      [POLICY]: () => json({ mostUpcoming: 10, strikes: 3 }),
      'POST /booking/v1/locations': created,
      [`POST /booking/v1/locations/${uuid(1)}/rooms`]: created,
      [`PUT /booking/v1/locations/${uuid(1)}/closed-days/2026-12-31`]: noContent,
      [`DELETE /booking/v1/locations/${uuid(1)}/closed-days/2026-12-25`]: noContent,
      'POST /booking/v1/class-types': created,
      'PUT /booking/v1/policy': noContent,
    },
    manager,
  )
  const newRoom = within(await screen.findByRole('form', { name: 'New room in North' }))
  await fill('New room', ' Court ', newRoom)
  await fill('Places', '0', newRoom)
  await click('Add room')
  expect(newRoom.getByText('Enter a number that makes sense.')).toBeVisible()
  await fill('Places', '4', newRoom)
  await click('Add room')

  await click(/^Open again: North/)
  await fill('Close for a day', '2026-12-31')
  await click('Close North for a day')
  await userEvent.click(
    within(await screen.findByRole('alertdialog')).getByRole('button', { name: 'Close' }),
  )

  const newPlace = within(screen.getByRole('form', { name: 'New place' }))
  await fill('Name', 'South', newPlace)
  await userEvent.selectOptions(newPlace.getByLabelText('Time zone'), 'Atlantic/Canary')
  await userEvent.click(newPlace.getByRole('button', { name: 'Add' }))

  const newType = within(await screen.findByRole('form', { name: 'New type of class' }))
  await fill('Name of the type', 'Spin', newType)
  await fill('Minutes', '4', newType)
  await userEvent.click(newType.getByRole('button', { name: 'Add' }))
  expect(newType.getByText('A whole number from 5 to 720.')).toBeVisible()
  await fill('Minutes', '45', newType)
  await userEvent.click(newType.getByRole('button', { name: 'Add' }))

  const rules = within(await screen.findByRole('form', { name: 'Rules for everybody' }))
  await fill('Classes ahead one person may have', '5', rules)
  await userEvent.click(rules.getByRole('button', { name: 'Save' }))

  await vi.waitFor(() => {
    expect(sent().map(({ body }) => body)).toEqual([
      { name: 'Court', capacity: 4 },
      undefined,
      undefined,
      { name: 'South', timeZone: 'Atlantic/Canary' },
      {
        name: 'Spin',
        minutes: 45,
        capacity: 15,
        waitlist: 5,
        opensHoursBefore: 168,
        cancelHoursBefore: 12,
        credits: 0,
      },
      { mostUpcoming: 5, strikes: 3 },
    ])
  })
})
