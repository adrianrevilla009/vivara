import { File as NodeFile } from 'node:buffer'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { scaleOf } from '@/components/training/line-chart'
import { plusDays, today } from '@/lib/dates'
import { appointment } from '@/test/appointments'
import { gymClass, booking, start, uuid } from '@/test/booking'
import { json, noContent, problem } from '@/test/fakes'
import { agreed, API, items, program, wod, workout } from '@/test/training'

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}

test('the scale is round, holds all values and need not start at zero', () => {
  expect(scaleOf([80.2, 82.9])).toEqual([80, 82, 84])
  expect(scaleOf([0, 12_000])).toEqual([0, 10_000, 20_000])
  for (const values of [[70], [0], [61.3, 61.4], [99, 101], [19, 41], [3, 3000]]) {
    const [low, , high] = scaleOf(values)
    expect(low).toBeLessThanOrEqual(Math.min(...values))
    expect(high).toBeGreaterThanOrEqual(Math.max(...values))
    expect(high).toBeGreaterThan(low)
  }
})

test('a figure is noted, shown over time and removed', async () => {
  const day = today()
  const { sent } = start('/figures', {
    ...agreed,
    [`GET ${API}/figures`]: () =>
      items(
        { on: plusDays(day, -7), value: 81.5, source: 'APPLE_HEALTH' },
        { on: day, value: 80.4, source: 'MANUAL' },
      ),
    [`PUT ${API}/figures/WEIGHT/${day}`]: noContent,
    [`DELETE ${API}/figures/WEIGHT/${day}`]: noContent,
  })
  expect(await screen.findByText(/^Latest: 80.4 kg on .*noted by hand/)).toBeVisible()
  await userEvent.type(await screen.findByLabelText('Weight (kg)'), '8')
  await click('Save')
  expect(await screen.findByText('Enter a number from 20 to 500.')).toBeVisible()
  await userEvent.type(screen.getByLabelText('Weight (kg)'), '0,2')
  await click('Save')
  await screen.findByText('Saved.')
  await click(/^Remove the figure of/)
  await click('Remove')
  expect(sent().map(({ to, body }) => [to, body])).toEqual([
    [`PUT ${API}/figures/WEIGHT/${day}`, { value: 80.2 }],
    [`DELETE ${API}/figures/WEIGHT/${day}`, undefined],
  ])
})

test('sleep is typed in hours and kept in minutes', async () => {
  const { sent } = start('/figures', {
    ...agreed,
    [`GET ${API}/figures`]: () => items(),
    [`PUT ${API}/figures/SLEEP/${today()}`]: noContent,
  })
  await userEvent.selectOptions(await screen.findByLabelText('Figure'), 'Sleep')
  expect(await screen.findByText('Nothing noted in this time.')).toBeVisible()
  await userEvent.type(await screen.findByLabelText('Sleep (hours)'), '7.5')
  await click('Save')
  await screen.findByText('Saved.')
  expect(sent()[0]?.body).toEqual({ value: 450 })
})

test('a file is sent as it is, and what was new is said', async () => {
  const answers = [
    () => problem(422, 'training.unreadable-file'),
    () => json({ format: 'GPX', workouts: 1, figures: 0, known: 0 }),
    () => json({ format: 'GPX', workouts: 0, figures: 0, known: 1 }),
  ]
  const { sent, asked } = start('/figures', {
    ...agreed,
    [`GET ${API}/figures`]: () => items(),
    // The fake reads bodies as JSON.
    [`POST ${API}/imports`]: () => (answers.shift() ?? noContent)(),
  })
  const field = await screen.findByLabelText('File (ZIP, XML, FIT or GPX)')
  // Only Node's own files can be sent by Node's requests.
  await userEvent.upload(field, new NodeFile(['{"track":1}'], 'run.gpx') as unknown as File)
  await click('Take it in')
  expect(await screen.findByText(/^This is not a file we can read/)).toBeVisible()
  await click('Take it in')
  expect(await screen.findByText('New: 1 workout and 0 figures of days.')).toBeVisible()
  await click('Take it in')
  expect(await screen.findByText('We knew all of it already.')).toBeVisible()
  expect(sent()[0]?.body).toEqual({ track: 1 })
  expect(asked(`POST ${API}/imports`)[0]?.get('timeZone')).toBe('Europe/Madrid')

  const large = new File(['x'], 'export.zip')
  vi.spyOn(large, 'size', 'get').mockReturnValue(300 * 1024 * 1024)
  await userEvent.upload(field, large)
  expect(await screen.findByText('This file is too large: at most 200 MB.')).toBeVisible()
  expect(screen.getByRole('button', { name: 'Take it in' })).toBeDisabled()
})

test('the calendar puts everything of a week together and says when a part is away', async () => {
  let away = true
  const now = new Date().toISOString()
  start('/calendar', {
    ...agreed,
    'GET /booking/v1/bookings': () => items(gymClass({ startsAt: now, booking: booking() })),
    'GET /video-sessions/v1/appointments': () =>
      items(
        appointment({ startsAt: now }),
        appointment({ id: uuid(5), title: 'Gone', status: 'CANCELLED', startsAt: now }),
      ),
    [`GET ${API}/workouts`]: () => (away ? problem(500, 'x') : items(workout())),
    [`GET ${API}/me/programs`]: () => items(program()),
    [`GET ${API}/wods`]: () => items(wod()),
    'GET /query-service/v1/nutrition/days': () =>
      json({
        days: [{ date: today(), totals: { energyKcal: 2100 }, goal: null }],
        average: {},
        incomplete: [],
      }),
  })
  expect(await screen.findByRole('link', { name: /Nutrition with Eva/ })).toBeVisible()
  expect(await screen.findByRole('link', { name: /Yoga/ })).toBeVisible()
  expect(await screen.findByRole('link', { name: 'Second' })).toBeVisible()
  expect(await screen.findByRole('link', { name: 'Tuesday burner' })).toBeVisible()
  expect(await screen.findByRole('link', { name: '2,100 kcal' })).toBeVisible()
  expect(screen.queryByText(/Gone/)).toBeNull()
  // The session that was done is there as its workout.
  expect(screen.queryByRole('link', { name: 'First' })).toBeNull()
  away = false
  await click('Try again')
  expect(await screen.findByRole('link', { name: 'Legs' })).toBeVisible()
  expect(screen.getAllByText('Nothing here.')).toHaveLength(6)
})
