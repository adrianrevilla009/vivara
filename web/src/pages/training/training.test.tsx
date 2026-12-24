import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test, vi } from 'vitest'
import { today } from '@/lib/dates'
import { start, uuid } from '@/test/booking'
import { json, me, noContent, problem } from '@/test/fakes'
import {
  agreed,
  API,
  items,
  OWN,
  program,
  PULL_UP,
  ROWING,
  SQUAT,
  wod,
  workout,
} from '@/test/training'

const click = async (name: string | RegExp) => {
  await userEvent.click(await screen.findByRole('button', { name }))
}
const fill = async (label: string | RegExp, text: string, where = screen) => {
  const field = await where.findByLabelText(label)
  await userEvent.clear(field)
  if (text) await userEvent.type(field, text)
}
const inGroup = async (name: string) =>
  within(await screen.findByRole('group', { name })) as unknown as typeof screen
const choose = async (label: string, option: string, where = screen) => {
  await userEvent.selectOptions(await where.findByLabelText(label), option)
}
const staff = ['training:manage', 'members:read']
const none = { reps: null, grams: null, seconds: null, metres: null, rpe: null }

test('the overview shows the streak, what comes next and what was done', async () => {
  const { sent } = start('/training', {
    ...agreed,
    [`GET ${API}/streak`]: () => json({ weeks: 3, thisWeek: 1 }),
    [`GET ${API}/me/programs`]: () => items(program()),
    [`GET ${API}/workouts`]: () =>
      items(workout(), workout({ id: uuid(9), title: 'Run', metres: 5200, sets: [] })),
    [`DELETE ${API}/assignments/${uuid(2)}`]: noContent,
  })

  expect(await screen.findByText('3 weeks')).toBeVisible()
  expect(await screen.findByText('1 day')).toBeVisible()
  expect(await screen.findByText('1 of 2 sessions done')).toBeVisible()
  expect(await screen.findByText('Back squat: 2 sets · 5 × 80 kg')).toBeVisible()
  expect(screen.queryByText(/^First/)).toBeNull()
  expect(screen.getByRole('link', { name: 'Log it: Second' })).toHaveAttribute(
    'href',
    `/training/log?program=${uuid(2)}&session=1`,
  )
  expect(await screen.findByText('1 set · 1:04:31')).toBeVisible()
  expect(screen.getByText('5.2 km · 1:04:31')).toBeVisible()
  await click('End the program Strength')
  await click('End')
  expect(sent()).toMatchObject([{ to: `DELETE ${API}/assignments/${uuid(2)}` }])
})

test('without the consent a workout cannot be written down', async () => {
  start('/training/log', { 'PUT /identity/v1/me': () => json(me()) })
  expect(await screen.findByText('Training needs your consent')).toBeVisible()
  expect(screen.queryByRole('form', { name: 'What I did' })).toBeNull()
})

test('a workout is logged set by set, and its records are shown', async () => {
  const best = { exerciseId: SQUAT.id, kind: 'WEIGHT', size: 5, value: 102_500, on: today() }
  const { sent } = start('/training/log?seconds=750', {
    ...agreed,
    [`POST ${API}/workouts`]: () => json({ id: uuid(1), records: [best] }, 201),
  })
  await fill('Name', 'Legs')
  expect(screen.getByLabelText('Duration (min:s)')).toHaveValue('12:30')
  await click('Add a set')
  const first = await inGroup('Set 1')
  // Retired ones are not offered.
  expect(first.queryByRole('option', { name: 'Old lift' })).toBeNull()
  await choose('Exercise', 'Back squat', first)
  await click('Save')
  expect(await first.findAllByText('Enter a number that makes sense.')).toHaveLength(2)
  expect(sent()).toEqual([])
  await fill('Repetitions', '5', first)
  await fill('Weight (kg)', '102,5', first)
  await click('Add a set')
  const second = await inGroup('Set 2')
  expect(second.getByLabelText('Weight (kg)')).toHaveValue('102,5')
  await choose('Exercise', 'Rowing', second)
  await fill('Distance (m)', '500', second)
  await fill('Time (min:s)', '105', second)
  await click('Save')
  expect(await second.findByText('Write it as 4:30 or 1:04:30.')).toBeVisible()
  await fill('Time (min:s)', '1:45', second)
  await click('Add a set')
  await click('Remove set 3')
  await click('Save')

  expect(await screen.findByText('Logged, and you were never better at this')).toBeVisible()
  expect(screen.getByText('5 × 102.5 kg')).toBeVisible()
  expect(sent()).toMatchObject([
    {
      to: `POST ${API}/workouts`,
      body: {
        on: today(),
        title: 'Legs',
        seconds: 750,
        note: '',
        sets: [
          { ...none, exerciseId: SQUAT.id, reps: 5, grams: 102_500 },
          { ...none, exerciseId: ROWING.id, metres: 500, seconds: 105 },
        ],
      },
    },
  ])
  expect(sent()[0]?.key).toBeTruthy()
})

test('a planned session fills the form and is ticked off', async () => {
  const { sent } = start(`/training/log?program=${uuid(2)}&session=1`, {
    ...agreed,
    [`GET ${API}/me/programs`]: () => items(program()),
    [`POST ${API}/workouts`]: () => json({ id: uuid(1), records: [] }, 201),
  })
  expect(await screen.findByLabelText('Name')).toHaveValue('Second')
  expect(screen.getAllByRole('group', { name: /^Set \d/ })).toHaveLength(2)
  await click('Save')
  expect(await screen.findByText('Your workout is logged.')).toBeVisible()
  expect(sent()[0]?.body).toMatchObject({ assignmentId: uuid(2), session: 1 })
})

test('a workout of a watch says what was measured, and can be changed and deleted', async () => {
  const one = `${API}/workouts/${uuid(1)}`
  const { sent } = start(`/training/workouts/${uuid(1)}`, {
    ...agreed,
    [`GET ${one}`]: () =>
      json(workout({ source: 'FIT', metres: 5200, kcal: 410, averageHeartRate: 150 })),
    [`PUT ${one}`]: noContent,
    [`DELETE ${one}`]: noContent,
  })
  expect(await screen.findByText(/From a FIT file: 5.2 km · 410 kcal · 150 beats/)).toBeVisible()
  await fill('Note', 'Tired')
  await click('Save')
  expect(await screen.findByText('Saved.')).toBeVisible()
  expect(sent()[0]).toMatchObject({ to: `PUT ${one}`, body: { note: 'Tired', seconds: 3871 } })
  await click('Delete the workout')
  await userEvent.click(within(screen.getByRole('alertdialog')).getByText('Delete the workout'))
  expect(await screen.findByRole('heading', { level: 1, name: 'Training' })).toBeVisible()
  expect(sent().at(-1)?.to).toBe(`DELETE ${one}`)
})

test('records lead to the progress of an exercise', async () => {
  const best = { exerciseId: SQUAT.id, kind: 'WEIGHT', on: '2026-12-01', workoutId: uuid(1) }
  const point = (on: string, value: number) => ({ on, value })
  start('/training/records', {
    ...agreed,
    [`GET ${API}/records`]: () =>
      items(
        { ...best, size: 5, value: 100_000 },
        { ...best, size: 1, value: 120_000 },
        { ...best, exerciseId: PULL_UP.id, kind: 'REPS', size: 0, value: 12 },
        { ...best, exerciseId: ROWING.id, kind: 'DISTANCE', size: 500, value: 105 },
      ),
    [`GET ${API}/exercises/${SQUAT.id}/progress`]: () =>
      json({
        measure: 'WEIGHT',
        items: [point('2026-10-01', 110_000), point('2026-12-01', 120_000)],
      }),
  })
  expect(await screen.findByText('1 × 120 kg')).toBeVisible()
  expect(screen.getByText('12 reps')).toBeVisible()
  expect(screen.getByText('500 m · 1:45')).toBeVisible()
  await userEvent.click(screen.getByRole('link', { name: 'Back squat' }))
  const table = within(await screen.findByRole('table', { hidden: true }))
  expect(table.getAllByRole('row', { hidden: true }).map((row) => row.textContent)).toEqual([
    'DayValue',
    'Dec 1, 2026120 kg',
    'Oct 1, 2026110 kg',
  ])
})

test('exercises are found by a part of their name, and staff add and remove their own', async () => {
  const { sent } = start(
    '/training/exercises',
    {
      ...agreed,
      [`POST ${API}/exercises`]: () => json({ id: uuid(9) }, 201),
      [`DELETE ${API}/exercises/${OWN.id}`]: noContent,
    },
    staff,
  )
  expect(await screen.findByText('5 exercises')).toBeVisible()
  await fill('Search', 'pull')
  expect(await screen.findByText('1 exercise')).toBeVisible()
  await fill('Search', '')
  await click('Remove Atlas stone')
  await click('Remove')
  await click('Add')
  expect(await screen.findByText('Choose at least one.')).toBeVisible()
  await fill('Name', 'Log lift')
  await userEvent.click(screen.getByLabelText('Shoulders'))
  await click('Add')
  await screen.findByText('Saved.')
  expect(sent().map(({ to, body }) => [to, body])).toEqual([
    [`DELETE ${API}/exercises/${OWN.id}`, undefined],
    [
      `POST ${API}/exercises`,
      { name: 'Log lift', measure: 'WEIGHT', muscles: ['SHOULDERS'], equipment: 'NONE' },
    ],
  ])
})

test('a result of the day is noted, and the leaderboard shows who wants to be seen', async () => {
  const one = `${API}/wods/${uuid(3)}`
  const place = { rank: 1, name: 'Leo', value: 510, finished: true, scaled: false, me: false }
  let mine = false
  const { sent } = start('/training/wods', {
    ...agreed,
    [`GET ${API}/wods`]: () =>
      items(
        wod(
          mine
            ? {
                mine: {
                  id: uuid(8),
                  on: today(),
                  value: 80,
                  finished: false,
                  scaled: true,
                  splits: [],
                },
              }
            : {},
        ),
      ),
    [`PUT ${one}/result`]: () => {
      mine = true
      return noContent()
    },
    [`GET ${one}/leaderboard`]: () =>
      json({
        scoring: 'TIME',
        items: [place, { ...place, rank: 2, name: 'Demo', value: 80, finished: false, me: true }],
      }),
    [`PUT ${API}/me/leaderboards`]: noContent,
  })
  await click('Note my result')
  const form = within(screen.getByRole('form', { name: 'My result' }))
  await userEvent.click(form.getByRole('button', { name: 'Save' }))
  expect(await form.findByText('Write it as 4:30 or 1:04:30.')).toBeVisible()
  await userEvent.click(form.getByLabelText('The time ran out before I finished'))
  await fill('Repetitions', '80')
  await userEvent.click(form.getByLabelText('I did an easier version'))
  await userEvent.click(form.getByRole('button', { name: 'Save' }))
  expect(await screen.findByText('80 reps, time ran out')).toBeVisible()
  expect(sent()[0]?.body).toEqual({ value: 80, finished: false, scaled: true })

  await userEvent.click(screen.getByText('Leaderboard'))
  const board = await screen.findByRole('list', { name: 'Leaderboard' })
  expect(board).toHaveTextContent(/1Leo 8:30.*2Demo \(me\)80 reps, time ran out/)

  const choice = screen.getByRole('form', { name: 'Me on leaderboards' })
  await userEvent.click(within(choice).getByLabelText('Show my results to people of this centre'))
  expect(within(choice).getByLabelText('Name that others see')).toHaveValue('Demo')
  await userEvent.click(within(choice).getByRole('button', { name: 'Save' }))
  await within(choice).findByText('Saved.')
  expect(sent().at(-1)?.body).toEqual({ shown: true, name: 'Demo' })
})

test('staff publish a workout of the day and take it back', async () => {
  const { sent } = start(
    '/training/wods',
    {
      ...agreed,
      [`GET ${API}/wods`]: () => items(wod({ scoring: 'ROUNDS' })),
      [`POST ${API}/wods`]: () => json({ id: uuid(4) }, 201),
      [`DELETE ${API}/wods/${uuid(3)}`]: noContent,
    },
    staff,
  )
  await click('Publish')
  expect(await screen.findByText('Say what to do.')).toBeVisible()
  await fill('Name', 'Rest day')
  await fill('What to do', 'Sleep')
  await choose('What counts', 'As many rounds as possible')
  await click('Publish')
  await screen.findByText('Saved.')
  await click('Remove Tuesday burner')
  await click('Remove')
  expect(sent().map(({ to, body }) => [to, body])).toEqual([
    [`POST ${API}/wods`, { on: today(), title: 'Rest day', text: 'Sleep', scoring: 'ROUNDS' }],
    [`DELETE ${API}/wods/${uuid(3)}`, undefined],
  ])
})

const hyrox = { code: 'HYROX', scoring: 'TIME', segments: ['RUN_1', 'SKI_ERG'] }
const cindy = { code: 'CINDY', scoring: 'ROUNDS', segments: [] }

test('the parts of a race make its time', async () => {
  const path = `${API}/benchmarks/HYROX`
  const result = {
    id: uuid(5),
    on: '2026-12-01',
    value: 540,
    finished: true,
    scaled: false,
    splits: [270, 270],
  }
  const { sent } = start('/training/benchmarks/HYROX', {
    ...agreed,
    [`GET ${API}/benchmarks`]: () => items(hyrox, cindy),
    [`GET ${path}/results`]: () => items(result),
    [`GET ${path}/leaderboard`]: () => json({ scoring: 'TIME', items: [] }),
    [`POST ${path}/results`]: () => json({ id: uuid(6) }, 201),
    [`DELETE ${path}/results/${uuid(5)}`]: noContent,
  })
  expect(await screen.findByText('Nobody shows a result here yet.')).toBeVisible()
  const form = within(await screen.findByRole('form', { name: 'Note a result' }))
  await userEvent.click(form.getByRole('button', { name: 'Save' }))
  expect(await form.findByText('Write it as 4:30 or 1:04:30.')).toBeVisible()
  await waitFor(() => {
    expect(form.getByLabelText('Total time (min:s)')).toHaveFocus()
  })
  await userEvent.type(form.getByLabelText('Run 1'), '4:30')
  await userEvent.type(form.getByLabelText('Ski erg'), '4:15')
  expect(form.getByLabelText('Total time (min:s)')).toHaveValue('8:45')
  await userEvent.click(form.getByRole('button', { name: 'Save' }))
  await form.findByText('Saved.')
  await click(/^Remove the result of December 1/)
  await click('Remove')
  expect(sent()).toMatchObject([
    { to: `POST ${path}/results`, body: { splits: [270, 255], finished: true, scaled: false } },
    { to: `DELETE ${path}/results/${uuid(5)}` },
  ])
})

test('rounds are counted with the repetitions of the last one', async () => {
  const path = `${API}/benchmarks/CINDY`
  const { sent } = start('/training/benchmarks', {
    ...agreed,
    [`GET ${API}/benchmarks`]: () => items(hyrox, cindy),
    [`GET ${path}/results`]: () => items(),
    [`GET ${path}/leaderboard`]: () => problem(500, 'x'),
    [`POST ${path}/results`]: () => json({ id: uuid(6) }, 201),
  })
  await userEvent.click(await screen.findByRole('link', { name: 'Cindy' }))
  await fill('Full rounds', '17')
  await fill('Repetitions', '12')
  const form = within(screen.getByRole('form', { name: 'Note a result' }))
  await userEvent.click(form.getByRole('button', { name: 'Save' }))
  await form.findByText('Saved.')
  expect(sent()[0]?.body).toMatchObject({ value: 17_012, finished: true })
})

test('staff write a program, give it to a person and end it', async () => {
  const given = {
    id: uuid(7),
    title: 'Strength',
    person: { personId: uuid(201), name: 'Leo' },
    startsOn: '2030-01-07',
    sessions: 6,
    done: 2,
  }
  const { sent } = start(
    '/training/programs/new',
    {
      ...agreed,
      [`GET ${API}/programs`]: () => items({ id: uuid(2), title: 'Strength', sessions: 6 }),
      [`GET ${API}/assignments`]: () => items(given),
      [`POST ${API}/programs`]: () => json({ id: uuid(2) }, 201),
      [`POST ${API}/programs/${uuid(2)}/assignments`]: () => json({ id: uuid(7) }, 201),
      [`DELETE ${API}/assignments/${uuid(7)}`]: noContent,
      [`DELETE ${API}/programs/${uuid(2)}`]: noContent,
      'GET /tenant/v1/members': () =>
        json({
          items: [
            {
              id: uuid(101),
              personId: uuid(201),
              name: 'Leo',
              email: 'leo@vivara.example',
              role: 'CLIENT',
              joinedAt: '2026-12-01T10:30:00Z',
            },
          ],
          nextCursor: null,
        }),
    },
    staff,
  )
  await fill('Name', 'Strength')
  await click('Save the program')
  expect(await screen.findByText('Fill this in.')).toBeVisible()
  await fill('Name of the session', 'Heavy day')
  await click('Add an exercise to session 1')
  await choose('Exercise', 'Back squat')
  await fill('Sets', '5')
  // A plan may leave the weight open.
  await fill('Repetitions', '3')
  await click('Add a session')
  expect(screen.getAllByLabelText('Name of the session')).toHaveLength(2)
  await click('Remove the session 2')
  await click('Save the program')

  expect(await screen.findByText('6 sessions')).toBeVisible()
  expect(await screen.findByText(/2 of 6 sessions done/)).toBeVisible()
  await click('Give')
  await fill('Person', 'Leo')
  await click(/^Leo/)
  await fill('First day', '')
  await userEvent.type(screen.getByLabelText('First day'), '2030-01-07')
  await click('Give')
  await screen.findByText('Saved.')
  await click('End Strength for Leo')
  await click('End')
  await click('Remove Strength')
  await click('Remove')
  expect(sent().map(({ to, body }) => [to, body])).toEqual([
    [
      `POST ${API}/programs`,
      {
        title: 'Strength',
        sessions: [
          {
            week: 1,
            day: 1,
            title: 'Heavy day',
            note: '',
            work: [{ ...none, exerciseId: SQUAT.id, sets: 5, reps: 3 }],
          },
        ],
      },
    ],
    [
      `POST ${API}/programs/${uuid(2)}/assignments`,
      { personId: uuid(201), name: 'Leo', startsOn: '2030-01-07' },
    ],
    [`DELETE ${API}/assignments/${uuid(7)}`, undefined],
    [`DELETE ${API}/programs/${uuid(2)}`, undefined],
  ])
})

test('a known program opens with what it says', async () => {
  const [, second] = program().sessions
  const { sent } = start(
    `/training/programs/${uuid(2)}`,
    {
      ...agreed,
      [`GET ${API}/programs/${uuid(2)}`]: () =>
        json({ id: uuid(2), title: 'Strength', sessions: [second] }),
      [`PUT ${API}/programs/${uuid(2)}`]: noContent,
    },
    staff,
  )
  expect(await screen.findByLabelText('Weight (kg)')).toHaveValue('80')
  await fill('Weight (kg)', '85')
  await click('Save the program')
  await screen.findByRole('heading', { level: 1, name: 'Programs' })
  expect(sent()[0]).toMatchObject({
    to: `PUT ${API}/programs/${uuid(2)}`,
    body: { sessions: [{ week: 1, day: 3, work: [{ sets: 2, reps: 5, grams: 85_000 }] }] },
  })
})

test('clients neither see nor open the programs of the centre', async () => {
  start('/training/programs', agreed)
  expect(await screen.findByText('You may not do this in this centre.')).toBeVisible()
  expect(screen.queryByRole('link', { name: 'Programs' })).toBeNull()
})

test('the timer runs, pauses and hands its time to the log', async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true })
  const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime.bind(vi) })
  const press = async (name: string) => user.click(await screen.findByRole('button', { name }))
  try {
    start('/training/timer', agreed)
    await user.selectOptions(await screen.findByLabelText('Kind'), 'Intervals')
    await user.clear(screen.getByLabelText('Rounds'))
    await press('Start')
    expect(await screen.findByText('Enter a number that makes sense.')).toBeVisible()
    await user.type(screen.getByLabelText('Rounds'), '2')
    await press('Start')
    expect(await screen.findByText('Get ready')).toBeVisible()
    await vi.advanceTimersByTimeAsync(11_000)
    expect(screen.getByRole('status')).toHaveTextContent('Work · round 1 of 2')
    await press('Pause')
    const shown = screen.getByRole('timer').textContent
    await vi.advanceTimersByTimeAsync(60_000)
    expect(screen.getByRole('timer')).toHaveTextContent(shown)
    await press('Go on')
    // A page in the background gets no ticks, and one when it comes back.
    vi.setSystemTime(Date.now() + 20_000)
    await vi.advanceTimersByTimeAsync(200)
    expect(screen.getByRole('status')).toHaveTextContent('Rest · round 1 of 2')
    await vi.advanceTimersByTimeAsync(40_000)
    expect(screen.getByRole('timer')).toHaveTextContent('0:50')
    expect(screen.getByRole('link', { name: 'Log this workout' })).toHaveAttribute(
      'href',
      '/training/log?seconds=50',
    )
    await press('New timer')
    expect(screen.getByLabelText('Rounds')).toHaveValue('2')
  } finally {
    vi.useRealTimers()
  }
})
