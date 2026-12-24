import { expect, type Page } from '@playwright/test'
import en from '../src/i18n/en.json' with { type: 'json' }
import es from '../src/i18n/es.json' with { type: 'json' }
import { overflow, signIn, test, violations } from './test'

const uuid = (n: number) => `0195d3a0-0000-7000-8000-${String(n).padStart(12, '0')}`
const today = new Date().toLocaleDateString('sv')
const day = (ago: number) => new Date(Date.now() - ago * 86_400_000).toLocaleDateString('sv')

const exercise = (n: number, en: string, es: string, measure: string, muscle: string) => ({
  id: uuid(n),
  name: null,
  names: { en, es },
  measure,
  muscles: [muscle],
  equipment: 'BARBELL',
  own: false,
})
const exercises = [
  exercise(1, 'Back squat', 'Sentadilla trasera', 'WEIGHT', 'LEGS'),
  exercise(2, 'Dumbbell shoulder press', 'Press de hombros con mancuernas', 'WEIGHT', 'SHOULDERS'),
  exercise(3, 'Rowing', 'Remo en máquina', 'DISTANCE', 'BACK'),
  { ...exercise(4, '', '', 'REPS', 'ARMS'), name: 'Flexión con palmada', names: null, own: true },
]
const best = { exerciseId: uuid(1), kind: 'WEIGHT', workoutId: uuid(10) }
const session = {
  week: 1,
  day: 1,
  title: 'Piernas y espalda, con calma',
  note: 'Calienta bien.',
  work: [{ exerciseId: uuid(1), sets: 5, reps: 5, grams: 80_000 }],
}
const workout = {
  id: uuid(10),
  on: today,
  title: 'Entrenamiento de fuerza por la mañana',
  source: 'FIT',
  sets: [{ exerciseId: uuid(1), reps: 5, grams: 100_000 }],
  note: '',
  seconds: 3600,
  metres: 5200,
  kcal: 410,
  averageHeartRate: 150,
}
const place = { finished: true, scaled: false, me: false }
const stations = ['SKI_ERG', 'SLED_PUSH', 'SLED_PULL', 'BURPEE_BROAD_JUMPS']
const benchmarks = [
  { code: 'FRAN', scoring: 'TIME', segments: [] },
  { code: 'HYROX', scoring: 'TIME', segments: stations.flatMap((s, i) => [`RUN_${i + 1}`, s]) },
]
const result = { id: uuid(20), on: day(3), value: 510, finished: true, scaled: false, splits: [] }

/** Plays the training service; what is written comes back in `written`. */
async function fakeTraining(page: Page) {
  const written: { to: string; body: string | null }[] = []
  const known: Record<string, object> = {
    exercises: { items: exercises },
    streak: { weeks: 7, thisWeek: 2 },
    workouts: { items: [workout] },
    [`workouts/${uuid(10)}`]: workout,
    records: {
      items: [1, 3, 5].map((size) => ({ ...best, size, value: 130_000 - size * 5000, on: day(9) })),
    },
    [`exercises/${uuid(1)}/progress`]: {
      measure: 'WEIGHT',
      items: [90, 104.5, 101, 112.5, 120].map((kg, i) => ({
        on: day(100 - i * 20),
        value: kg * 1000,
      })),
    },
    'me/programs': {
      items: [
        {
          id: uuid(30),
          title: 'Fuerza para principiantes',
          startsOn: today,
          sessions: [{ ...session, on: today, done: false }],
        },
      ],
    },
    'me/leaderboards': { shown: true, name: 'Ana' },
    wods: {
      items: [
        {
          id: uuid(40),
          on: today,
          title: 'El martes que quema',
          text: '21-15-9\nThrusters\nDominadas',
          scoring: 'TIME',
          mine: result,
        },
      ],
    },
    [`wods/${uuid(40)}/leaderboard`]: {
      scoring: 'TIME',
      items: [
        { ...place, rank: 1, name: 'María Fernanda Etxeberria de la Concepción', value: 480 },
        { ...place, rank: 2, name: 'Ana', value: 510, me: true },
      ],
    },
    benchmarks: { items: benchmarks },
    'benchmarks/HYROX/results': {
      items: [{ ...result, value: 4350, splits: benchmarks[1]?.segments.map(() => 270) }],
    },
    'benchmarks/HYROX/leaderboard': { scoring: 'TIME', items: [] },
    programs: { items: [{ id: uuid(30), title: 'Fuerza para principiantes', sessions: 12 }] },
    [`programs/${uuid(30)}`]: {
      id: uuid(30),
      title: 'Fuerza para principiantes',
      sessions: [session, { ...session, day: 3 }],
    },
    assignments: {
      items: [
        {
          id: uuid(50),
          title: 'Fuerza para principiantes',
          person: { personId: uuid(51), name: 'María Fernanda Etxeberria de la Concepción' },
          startsOn: today,
          sessions: 12,
          done: 4,
        },
      ],
    },
    figures: {
      items: Array.from({ length: 30 }, (_, i) => ({
        on: day(60 - i * 2),
        value: Math.round((82 - i * 0.12 + Math.sin(i) * 0.6) * 100) / 100,
        source: i % 3 ? 'APPLE_HEALTH' : 'MANUAL',
      })),
    },
  }
  await page.route('**/api/training/v1/**', async (route) => {
    const request = route.request()
    const path = new URL(request.url()).pathname.split('/v1/')[1] ?? ''
    if (request.method() === 'GET') {
      const answer = known[path]
      await route.fulfill(answer ? { json: answer } : { status: 404 })
      return
    }
    written.push({ to: `${request.method()} ${path}`, body: request.postData() })
    if (path === 'imports') {
      await route.fulfill({ json: { format: 'GPX', workouts: 1, figures: 0, known: 0 } })
    } else if (request.method() === 'POST') {
      const records = [{ ...best, size: 5, value: 105_000, on: today }]
      await route.fulfill({ status: 201, json: { id: uuid(60), records } })
    } else {
      await route.fulfill({ status: 204 })
    }
  })
  const consents = ['TERMS', 'PRIVACY_POLICY', 'HEALTH_DATA'].map((purpose, i) => ({
    purpose,
    required: i < 2,
    currentVersion: 1,
    inForce: true,
    decidedAt: '2026-12-01T10:30:00Z',
  }))
  await page.route('**/api/identity/v1/me', (route) =>
    route.fulfill({ json: { id: uuid(70), consents } }),
  )
  for (const others of ['booking/v1/bookings', 'video-sessions/v1/appointments']) {
    await page.route(`**/api/${others}`, (route) => route.fulfill({ json: { items: [] } }))
  }
  await page.route('**/api/query-service/v1/nutrition/days*', (route) =>
    route.fulfill({
      json: {
        days: [{ date: today, totals: { energyKcal: 2100 } }],
        average: {},
        incomplete: [],
      },
    }),
  )
  return written
}

test('somebody trains against the clock and writes it down', async ({ page }) => {
  const written = await fakeTraining(page)
  await page.clock.install()
  await page.goto('/training/timer')
  await signIn(page)
  await page.getByRole('button', { name: 'Start' }).click()
  await expect(page.getByText('Get ready')).toBeVisible()
  await page.clock.runFor(10_000 + 61_000)
  await page.getByRole('button', { name: 'Finish' }).click()
  await page.getByRole('link', { name: 'Log this workout' }).click()
  await expect(page.getByLabel('Duration')).toHaveValue(/^1:0\d$/)
  await page.getByLabel('Name', { exact: true }).fill('Fran')
  await page.getByRole('button', { name: 'Add a set' }).click()
  await page.getByLabel('Exercise').selectOption('Back squat')
  await page.getByLabel('Repetitions').fill('5')
  await page.getByLabel('Weight (kg)').fill('105')
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(page.getByText('5 × 105 kg')).toBeVisible()
  expect(written.map(({ to }) => to)).toEqual(['POST workouts'])
})

test('a file goes to the service as it is', async ({ page }) => {
  const written = await fakeTraining(page)
  await page.goto('/figures')
  await signIn(page)
  const file = { name: 'run.gpx', mimeType: 'application/gpx+xml', buffer: Buffer.from('<gpx/>') }
  await page.getByLabel('File (ZIP, XML, FIT or GPX)').setInputFiles(file)
  await page.getByRole('button', { name: 'Take it in' }).click()
  await expect(page.getByText('New: 1 workout and 0 figures of days.')).toBeVisible()
  expect(written).toEqual([{ to: 'POST imports', body: '<gpx/>' }])
})

for (const [scheme, locale, text] of [
  ['light', 'en-GB', en],
  ['dark', 'en-GB', en],
  ['light', 'es-ES', es],
] as const) {
  test.describe(`${scheme}, ${locale}`, () => {
    test.use({ locale })

    test('the training screens are accessible and fit the screen', async ({
      page,
      tenancy,
    }, info) => {
      test.setTimeout(180_000)
      tenancy.perms = ['training:manage', 'members:read']
      await fakeTraining(page)
      await page.emulateMedia({ colorScheme: scheme, reducedMotion: 'reduce' })
      await page.goto('/training')
      await signIn(page)
      const screens = [
        ['overview', '/training', text.training.title],
        ['calendar', '/calendar', text.calendar.title],
        ['log', `/training/log?program=${uuid(30)}&session=0`, text.training.log],
        ['workout', `/training/workouts/${uuid(10)}`, workout.title],
        ['records', '/training/records', text.records.title],
        [
          'progress',
          `/training/records/${uuid(1)}`,
          locale === 'es-ES' ? 'Sentadilla trasera' : 'Back squat',
        ],
        ['exercises', '/training/exercises', text.exercises.title],
        ['timer', '/training/timer', text.timer.title],
        ['wods', '/training/wods', text.wods.title],
        ['benchmarks', '/training/benchmarks', text.benchmarks.title],
        ['hyrox', '/training/benchmarks/HYROX', 'HYROX'],
        ['programs', '/training/programs', text.programs.title],
        ['program', `/training/programs/${uuid(30)}`, 'Fuerza para principiantes'],
        ['program-new', '/training/programs/new', text.programs.new],
        ['figures', '/figures', text.figures.title],
      ] as const
      for (const [name, path, heading] of screens) {
        await page.goto(path)
        await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible()
        await expect(page.getByText(text.common.loading)).toHaveCount(0)
        if (name === 'wods') await page.getByText(text.leaderboard.title, { exact: true }).click()
        if (name === 'timer') {
          await page.getByLabel(text.timer.kind).selectOption(text.timer.kinds.INTERVALS)
          expect(await violations(page), 'timer settings').toEqual([])
          await page.getByRole('button', { name: text.timer.start }).click()
        }
        expect(await violations(page), name).toEqual([])
        expect(await overflow(page), name).toBe(0)
        await page.screenshot({ path: info.outputPath(`${name}.png`), fullPage: true })
      }
    })
  })
}
