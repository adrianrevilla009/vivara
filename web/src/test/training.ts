import type { Exercise, MyProgram, Wod, Workout } from '@/api/client'
import { today } from '@/lib/dates'
import { uuid } from './booking'
import { consent, json, me } from './fakes'

export const API = '/training/v1'

const everybodys = (n: number, en: string, es: string, measure: Exercise['measure']): Exercise => ({
  id: uuid(300 + n),
  name: null,
  names: { en, es },
  measure,
  muscles: ['LEGS'],
  equipment: 'BARBELL',
  own: false,
  retired: false,
})
export const SQUAT = everybodys(1, 'Back squat', 'Sentadilla trasera', 'WEIGHT')
export const PULL_UP = everybodys(2, 'Pull-up', 'Dominada', 'REPS')
export const ROWING = everybodys(3, 'Rowing', 'Remo en máquina', 'DISTANCE')
export const PLANK = everybodys(4, 'Plank', 'Plancha', 'TIME')
export const OWN: Exercise = {
  ...everybodys(5, '', '', 'WEIGHT'),
  name: 'Atlas stone',
  names: null,
  own: true,
}
const OLD = { ...everybodys(6, 'Old lift', 'Antiguo', 'WEIGHT'), retired: true }
export const EXERCISES = [SQUAT, PULL_UP, ROWING, PLANK, OWN, OLD]

export const workout = (change: Partial<Workout> = {}): Workout => ({
  id: uuid(1),
  on: today(),
  title: 'Legs',
  source: 'MANUAL',
  sets: [{ exerciseId: SQUAT.id, reps: 5, grams: 102_500 }],
  note: '',
  seconds: 3871,
  metres: null,
  kcal: null,
  averageHeartRate: null,
  ...change,
})

export const program = (change: Partial<MyProgram> = {}): MyProgram => ({
  id: uuid(2),
  title: 'Strength',
  startsOn: today(),
  sessions: [
    { week: 1, day: 1, title: 'First', note: '', work: [], on: today(), done: true },
    {
      week: 1,
      day: 3,
      title: 'Second',
      note: 'Slowly',
      work: [{ exerciseId: SQUAT.id, sets: 2, reps: 5, grams: 80_000 }],
      on: today(),
      done: false,
    },
  ],
  ...change,
})

export const wod = (change: Partial<Wod> = {}): Wod => ({
  id: uuid(3),
  on: today(),
  title: 'Tuesday burner',
  text: '21-15-9\nThrusters',
  scoring: 'TIME',
  mine: null,
  ...change,
})

export const items = (...all: unknown[]) => json({ items: all })

/** Somebody who agreed to the use of their health data; `more` replaces and adds answers. */
export const agreed = {
  'PUT /identity/v1/me': () =>
    json({ ...me(), consents: [...me().consents.slice(0, 2), consent('HEALTH_DATA', true)] }),
  [`GET ${API}/exercises`]: () => items(...EXERCISES),
  [`GET ${API}/me/programs`]: () => items(),
  [`GET ${API}/me/leaderboards`]: () => json({ shown: false, name: null }),
}
