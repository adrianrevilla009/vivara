import { expect, test } from 'vitest'
import { parseAmount, typedAmount } from './amounts'
import { formatDay, isDay, plusDays, today } from './dates'

test('days are counted without a time zone', () => {
  expect(today(new Date(2026, 0, 5, 23, 59))).toBe('2026-01-05')
  expect(plusDays('2026-12-31', 1)).toBe('2027-01-01')
  expect(plusDays('2024-03-01', -1)).toBe('2024-02-29')
  expect(formatDay('2026-12-01', 'en-GB')).toBe('Tuesday 1 December')
})

test.each([undefined, '', 'today', '2026-02-30', '1999-12-31', '2200-01-01', '2026-1-1'])(
  '%s is no day of a diary',
  (text) => {
    expect(isDay(text)).toBe(false)
  },
)

test('a comma is as good as a point', () => {
  expect(['1,5', ' 1.5 ', '0', '20'].map((text) => parseAmount(text))).toEqual([1.5, 1.5, 0, 20])
  expect(['', '-1', '1e3', '1.2.3', 'a', '.5'].map((text) => parseAmount(text))).toEqual(
    Array.from({ length: 6 }, () => undefined),
  )
})

test.each([
  ['en-GB', '2,000', 2000],
  ['en-GB', '12,345.5', 12_345.5],
  ['en-GB', '1.125', 1.125],
  ['en-GB', '0,125', 0.125],
  ['es-ES', '2.000', 2000],
  ['es-ES', '1.234.567,5', 1_234_567.5],
  ['es-ES', '1,125', 1.125],
  ['es-ES', '1.5', 1.5],
])('in %s, %s is %d', (region, text, amount) => {
  expect(parseAmount(text, region)).toBe(amount)
  expect(parseAmount(typedAmount(amount, region), region)).toBe(amount)
})
