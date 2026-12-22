import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { expect, test } from 'vitest'
import { plusDays, today } from '@/lib/dates'
import { json, problem } from '@/test/fakes'
import { start } from '@/test/nutrition'
import { ceilingOf } from './energy-chart'

const DAYS = 'GET /query-service/v1/nutrition/days'
const logged = (date: string, energyKcal: number, goal: number | null) => ({
  date,
  entries: 1,
  totals: { energyKcal },
  incomplete: [],
  goal: goal === null ? null : { energyKcal: goal },
})

test('a week shows averages, a chart and the same as a table', async () => {
  start('/trends', {
    [DAYS]: () =>
      json({
        days: [logged(plusDays(today(), -1), 1500, null), logged(today(), 2100, 2000)],
        average: { energyKcal: 1800, proteinG: 80.25 },
        incomplete: ['proteinG'],
      }),
  })

  expect(await screen.findByText('1,800 kcal')).toBeVisible()
  expect(screen.getByText('2 days with entries')).toBeVisible()
  expect(screen.getByText('≥ 80.3 g')).toBeVisible()
  await userEvent.click(screen.getByText('Show as a table'))
  const rows = within(screen.getByRole('table')).getAllByRole('row')
  expect(rows).toHaveLength(3)
  expect(rows[1]).toHaveTextContent(/1,500 kcal–$/)
  expect(rows[2]).toHaveTextContent(/2,100 kcal2,000 kcal$/)

  const targets = document.querySelectorAll('svg rect')
  expect(targets).toHaveLength(7)
  fireEvent.pointerEnter(targets[6] ?? document.body)
  expect(screen.getByText(/Eaten: 2,100 kcal · Target: 2,000 kcal/)).toBeInTheDocument()

  await userEvent.selectOptions(screen.getByLabelText('Period'), 'Last 30 days')
  await waitFor(() => {
    expect(document.querySelectorAll('svg rect')).toHaveLength(30)
  })
})

test('a period without entries says so, and a failure can be tried again', async () => {
  let broken = true
  start('/trends', {
    [DAYS]: () =>
      broken ? problem(500, 'platform.internal') : json({ days: [], average: {}, incomplete: [] }),
  })
  expect(await screen.findByRole('alert')).toBeVisible()
  broken = false
  await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
  expect(await screen.findByText('No entries in this period.')).toBeVisible()
})

test('the chart ends at a round number', () => {
  expect([0, 1, 999, 1000, 2001, 6100, 8500].map(ceilingOf)).toEqual([
    1, 1, 1000, 1000, 3000, 8000, 10_000,
  ])
})
