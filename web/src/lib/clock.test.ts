import { expect, test } from 'vitest'
import { formatTime, parseTime } from './clock'
import { LEAD, lengthOf, momentOf, type TimerPlan } from './timer'

test('times are read as people write them, and a number alone is not guessed', () => {
  expect(parseTime('4:31')).toBe(271)
  expect(parseTime(' 1:04:31 ')).toBe(3871)
  expect(parseTime('72:30')).toBe(4350)
  for (const wrong of ['', '4', '4:7', '4:61', '1:70:00', '0:00', '49:00:00', '4.31']) {
    expect(parseTime(wrong), wrong).toBeUndefined()
  }
  for (const seconds of [5, 271, 3871]) expect(parseTime(formatTime(seconds))).toBe(seconds)
})

const at = (plan: TimerPlan, seconds: number) => momentOf(plan, LEAD + seconds)

test('there is time to get ready, and it does not count', () => {
  const plan = { kind: 'AMRAP', length: 600 } as const
  expect(momentOf(plan, 0)).toMatchObject({ phase: 'READY', shown: 10, spent: 0 })
  expect(momentOf(plan, 9.5)).toMatchObject({ phase: 'READY', shown: 1 })
  expect(at(plan, 0)).toMatchObject({ phase: 'WORK', shown: 600, down: true })
  expect(at(plan, 600)).toMatchObject({ phase: 'DONE', spent: 600 })
})

test('for time counts up, to the cap when there is one', () => {
  expect(at({ kind: 'FOR_TIME', cap: null }, 4000)).toMatchObject({ phase: 'WORK', shown: 4000 })
  expect(at({ kind: 'FOR_TIME', cap: 60 }, 59.9)).toMatchObject({ phase: 'WORK', shown: 59 })
  expect(at({ kind: 'FOR_TIME', cap: 60 }, 61)).toMatchObject({ phase: 'DONE', spent: 60 })
})

test('rounds follow each other, and nobody rests after the last', () => {
  const emom = { kind: 'EMOM', every: 60, rounds: 10 } as const
  expect(at(emom, 60)).toMatchObject({ phase: 'WORK', round: 2, rounds: 10, shown: 60 })
  expect(lengthOf(emom)).toBe(600)
  const tabata = { kind: 'INTERVALS', work: 20, rest: 10, rounds: 8 } as const
  expect(at(tabata, 19.5)).toMatchObject({ phase: 'WORK', round: 1, shown: 1 })
  expect(at(tabata, 20)).toMatchObject({ phase: 'REST', round: 1, shown: 10 })
  expect(at(tabata, 30)).toMatchObject({ phase: 'WORK', round: 2, shown: 20 })
  expect(lengthOf(tabata)).toBe(230)
  expect(at(tabata, 230).phase).toBe('DONE')
})
