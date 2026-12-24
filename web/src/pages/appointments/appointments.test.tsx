import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { consent, json, me, noContent, problem } from '@/test/fakes'
import { API, appointment, EVA, ME, ONE } from '@/test/appointments'
import { inHours, member, start, uuid } from '@/test/booking'

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const fill = async (label: string, text: string) => {
  const field = await screen.findByLabelText(label)
  await userEvent.clear(field)
  await userEvent.type(field, text)
}
const items = (...all: unknown[]) => json({ items: all })
const manager = ['appointments:manage', 'members:read']
const offered = { ...EVA, title: 'Nutrition', minutes: 30 }
const offer = {
  title: 'Nutrition',
  minutes: 30,
  pause: 5,
  timeZone: 'Europe/Madrid',
  hours: [{ day: 'MONDAY', from: '10:00', to: '14:00' }],
  questions: ['Allergies?'],
}

test('people see whom they meet, and what is over apart', async () => {
  start('/appointments', {
    [`GET ${API}/appointments`]: () =>
      items(
        appointment({ id: uuid(2), status: 'CANCELLED' }),
        appointment(),
        appointment({ id: uuid(3), professional: ME, client: { ...EVA, name: 'Leo' } }),
      ),
  })

  const ahead = within(await screen.findByRole('region', { name: 'Coming' }))
  expect(ahead.getByText('Nutrition with Eva')).toBeVisible()
  expect(ahead.getByText('Nutrition with Leo')).toBeVisible()
  const past = within(screen.getByRole('region', { name: 'Past and cancelled' }))
  expect(past.getByText('Cancelled')).toBeVisible()
  expect(screen.queryByRole('link', { name: 'My hours and questions' })).toBeNull()
})

test('an empty list leads to a booking, and a failed one can be tried again', async () => {
  let fails = true
  start('/appointments', {
    [`GET ${API}/appointments`]: () => (fails ? problem(500, 'x') : items()),
  })
  await screen.findByRole('alert')
  fails = false
  await click('Try again')
  expect(await screen.findByText('You have no coming appointments.')).toBeVisible()
  expect(screen.getByRole('link', { name: 'Book an appointment' })).toHaveAttribute(
    'href',
    '/appointments/new',
  )
})

test('a client chooses a day and a time; what somebody else took is said', async () => {
  let taken = true
  const slots = ['2030-01-14T09:00:00Z', '2030-01-14T09:30:00Z', '2030-01-15T09:00:00Z']
  const { sent } = start('/appointments/new', {
    [`GET ${API}/professionals`]: () => items(offered),
    [`GET ${API}/professionals/${EVA.personId}/slots`]: () =>
      json({ timeZone: 'Europe/Madrid', items: slots }),
    [`POST ${API}/appointments`]: () =>
      taken ? problem(409, 'video-sessions.slot-taken') : json({ id: uuid(1) }, 201),
    [`GET ${ONE}`]: () => json(appointment()),
    [`GET ${ONE}/summary`]: () => problem(404, 'platform.not-found'),
  })

  expect(await screen.findByRole('radio', { name: /10:30/ })).toBeVisible()
  expect(screen.getByRole('button', { name: 'Book' })).toBeDisabled()
  await userEvent.selectOptions(screen.getByLabelText('Day'), '2030-01-15')
  await userEvent.click(screen.getByRole('radio', { name: /10:00/ }))
  await click('Book')
  expect(await screen.findByText(/not free any more/)).toBeVisible()

  taken = false
  await click('Book')
  expect(await screen.findByRole('heading', { name: 'Nutrition with Eva' })).toBeVisible()
  expect(sent().at(-1)?.body).toEqual({ professionalId: EVA.personId, startsAt: slots[2] })
})

test.each([
  ['professionals', [], /Nobody in your centre/],
  ['free times', [offered], /Nothing is free/],
])('without %s it says so', async (_, professionals, text) => {
  start('/appointments/new', {
    [`GET ${API}/professionals`]: () => items(...professionals),
    [`GET ${API}/professionals/${EVA.personId}/slots`]: () =>
      json({ timeZone: 'Europe/Madrid', items: [] }),
  })
  expect(await screen.findByText(text)).toBeVisible()
})

test('a professional books for a client, once they offer something', async () => {
  const { sent } = start(
    '/appointments/new',
    {
      [`GET ${API}/professionals`]: () => items(),
      [`GET ${API}/me/offer`]: () => json(offer),
      'GET /tenant/v1/members': () => json({ items: [member(1, 'Leo')], next: null }),
      [`POST ${API}/me/clients/${uuid(201)}/appointments`]: () => json({ id: uuid(1) }, 201),
      [`GET ${ONE}`]: () => json(appointment()),
    },
    manager,
  )

  await click('Book')
  expect(await screen.findAllByText('Fill this in.')).toHaveLength(2)
  await vi.waitFor(() => {
    expect(screen.getByLabelText('Day and time')).toHaveFocus()
  })
  await userEvent.type(screen.getByLabelText('Find the client'), 'person1')
  await click(/^Leo/)
  await fill('Day and time', '2030-01-15T10:00')
  await click('Book')

  expect(await screen.findByRole('heading', { name: 'Nutrition with Eva' })).toBeVisible()
  expect(sent().at(-1)?.body).toEqual({ name: 'Leo', startsAt: '2030-01-15T09:00:00.000Z' })
})

test('who offers nothing yet is led to their hours', async () => {
  start('/appointments/new', { [`GET ${API}/professionals`]: () => items() }, manager)
  expect(await screen.findByRole('link', { name: 'My hours and questions' })).toHaveAttribute(
    'href',
    '/appointments/offer',
  )
})

test('a first offer is written and taken back', async () => {
  let known: unknown
  const { sent } = start(
    '/appointments/offer',
    {
      [`GET ${API}/me/offer`]: () => (known ? json(known) : problem(404, 'platform.not-found')),
      [`PUT ${API}/me/offer`]: (body) => {
        known = body
        return noContent()
      },
      [`DELETE ${API}/me/offer`]: () => {
        known = undefined
        return noContent()
      },
    },
    manager,
  )

  await click('Save')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await fill('Name', 'Nutrition')
  await click('Add hours')
  await userEvent.selectOptions(screen.getAllByLabelText('Day')[1] as HTMLElement, 'Friday')
  await click('Remove hours 1')
  await fill('To', '08:00')
  await click('Save')
  expect(await screen.findByText('The end must be after the beginning.')).toBeVisible()
  await fill('To', '12:30')
  await fill('Minutes', '30')
  await fill('Minutes between two', '10')
  await userEvent.selectOptions(screen.getByLabelText('Time zone'), 'Atlantic/Canary')
  await click('Add a question')
  await click('Add a question')
  await fill('Question 1', 'Allergies?')
  await click('Remove question 2')
  await click('Save')
  // It stays when the page reads the offer again and finds it known.
  expect(await screen.findByRole('button', { name: 'Offer no more appointments' })).toBeVisible()
  expect(screen.getByText('Saved.')).toBeVisible()

  await click('Offer no more appointments')
  await click('Offer no more appointments')
  expect(await screen.findByDisplayValue('45')).toBeVisible()
  expect(screen.queryByText('Saved.')).toBeNull()
  await vi.waitFor(() => {
    expect(sent().map(({ to }) => to)).toEqual([`PUT ${API}/me/offer`, `DELETE ${API}/me/offer`])
  })
  expect(sent()[0]?.body).toEqual({
    title: 'Nutrition',
    minutes: 30,
    pause: 10,
    timeZone: 'Atlantic/Canary',
    hours: [{ day: 'FRIDAY', from: '09:00', to: '12:30' }],
    questions: ['Allergies?'],
  })
})

test('clients have no hours to offer', async () => {
  start('/appointments/offer', {})
  expect(await screen.findByText(/You may not do this/)).toBeVisible()
})

const answers = () => items({ question: 'Allergies?', answer: '' })

test('a client consents, answers, reads the summary and cancels', async () => {
  let agreed = false
  let cancelled = false
  const person = () => {
    const { consents, id } = me()
    const health = consent('HEALTH_DATA', agreed)
    return { id, consents: [...consents.filter((one) => one.purpose !== 'HEALTH_DATA'), health] }
  }
  const { sent } = start(`/appointments/${uuid(1)}`, {
    'GET /identity/v1/me': () => json(person()),
    'PUT /identity/v1/me': () => json(person()),
    'PUT /identity/v1/me/consents/HEALTH_DATA': () => {
      agreed = true
      return json(person())
    },
    [`GET ${ONE}`]: () =>
      json(
        appointment({
          questions: 1,
          status: cancelled ? 'CANCELLED' : 'BOOKED',
          opensAt: inHours(1),
          startsAt: inHours(1.25),
          endsAt: inHours(2),
        }),
      ),
    [`GET ${ONE}/answers`]: answers,
    [`PUT ${ONE}/answers`]: noContent,
    [`GET ${ONE}/summary`]: () => json({ text: 'Drink more', shared: true }),
    [`DELETE ${ONE}`]: () => {
      cancelled = true
      return noContent()
    },
  })

  expect(await screen.findByText('Drink more')).toBeVisible()
  expect(screen.getByText(/The room opens at/)).toBeVisible()
  await click(/agree/i)
  await fill('Allergies?', 'Nuts')
  await click('Save')
  expect(await screen.findByText('Saved.')).toBeVisible()
  await click('Cancel the appointment')
  await click('Cancel the appointment')
  expect(await screen.findByText('Cancelled')).toBeVisible()
  expect(sent().find(({ to }) => to === `PUT ${ONE}/answers`)?.body).toEqual({ answers: ['Nuts'] })
})

test('a summary that is shared later shows up by itself', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  try {
    let shared = false
    start(`/appointments/${uuid(1)}`, {
      [`GET ${ONE}`]: () => json(appointment({ status: 'ENDED', endsAt: inHours(-1) })),
      [`GET ${ONE}/summary`]: () =>
        shared ? json({ text: 'Sleep more', shared: true }) : problem(404, 'platform.not-found'),
    })
    expect(await screen.findByText(/has ended/)).toBeVisible()
    expect(screen.queryByText('Sleep more')).toBeNull()
    shared = true
    await vi.advanceTimersByTimeAsync(15_000)
    expect(await screen.findByText('Sleep more')).toBeVisible()
  } finally {
    vi.useRealTimers()
  }
})

test('a professional reads the answers, keeps a note and shares a summary', async () => {
  let summary = { text: '', shared: false }
  const { sent } = start(
    `/appointments/${uuid(1)}`,
    {
      [`GET ${ONE}`]: () =>
        json(appointment({ professional: ME, client: EVA, status: 'ENDED', questions: 1 })),
      [`GET ${ONE}/answers`]: answers,
      [`GET ${ONE}/note`]: () => json({ text: '' }),
      [`PUT ${ONE}/note`]: () => problem(403, 'video-sessions.consent-needed'),
      [`GET ${ONE}/summary`]: () => json(summary),
      [`PUT ${ONE}/summary`]: (body) => {
        summary = body as typeof summary
        return noContent()
      },
    },
    manager,
  )

  expect(await screen.findByText('Not answered')).toBeVisible()
  await fill('Only you can read this', 'Tired')
  const [saveNote, saveSummary] = await screen.findAllByRole('button', { name: 'Save' })
  await userEvent.click(saveNote as HTMLElement)
  expect(await screen.findByText(/needs the client’s consent/)).toBeVisible()
  await fill('For your client, once you share it', 'Sleep more')
  await userEvent.click(screen.getByLabelText('Share with the client'))
  await userEvent.click(saveSummary as HTMLElement)

  expect(await screen.findByLabelText('Shared with the client')).toBeDisabled()
  expect(sent().at(-1)?.body).toEqual({ text: 'Sleep more', shared: true })
  expect(screen.queryByRole('button', { name: 'Cancel the appointment' })).toBeNull()
})

test('an appointment of others is not there', async () => {
  start(`/appointments/${uuid(1)}`, {})
  expect(await screen.findByRole('alert')).toHaveTextContent('does not exist')
})
