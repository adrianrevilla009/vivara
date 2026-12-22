import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Overview } from '@/api/client'
import { useOverview } from '@/api/nutrition'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Choice } from '@/components/nutrition/field'
import { Card, CardContent } from '@/components/ui/card'
import { GOAL_KEYS, useAmounts } from '@/lib/amounts'
import { formatDay, plusDays, today } from '@/lib/dates'
import { EnergyChart } from './energy-chart'

const PERIODS = [7, 30, 90] as const

export function TrendsPage() {
  const { t } = useTranslation()
  const [days, setDays] = useState<number>(PERIODS[0])
  const to = today()
  const from = plusDays(to, 1 - days)
  const overview = useOverview(from, to)
  return (
    <>
      <PageHeading title={t('trends.title')} text={t('trends.text')} />
      <Choice
        label={t('trends.period')}
        className="mb-4 max-w-60"
        value={days}
        onChange={(event) => {
          setDays(Number(event.target.value))
        }}
      >
        {PERIODS.map((count) => (
          <option key={count} value={count}>
            {t('trends.days', { count })}
          </option>
        ))}
      </Choice>
      {overview.isPending && <Loading />}
      {overview.isError && !overview.data && (
        <LoadError error={overview.error} retry={() => void overview.refetch()} />
      )}
      {overview.data?.days.length === 0 && (
        <Card>
          <p className="text-muted-foreground p-10 text-center">{t('trends.empty')}</p>
        </Card>
      )}
      {overview.data && overview.data.days.length > 0 && (
        <div className="grid gap-4">
          <Average of={overview.data} />
          <Card>
            <CardContent className="grid gap-4">
              <EnergyChart from={from} to={to} days={overview.data.days} />
              <DaysTable days={overview.data.days} />
            </CardContent>
          </Card>
        </div>
      )}
    </>
  )
}

function Average({ of: { days, average, incomplete } }: { of: Overview }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const partial = GOAL_KEYS.some((key) => incomplete.includes(key))
  return (
    <Card>
      <CardContent className="grid gap-4">
        <div>
          <h2 className="font-semibold">{t('trends.average')}</h2>
          <p className="text-muted-foreground text-sm">
            {t('trends.loggedDays', { count: days.length })}
          </p>
        </div>
        <dl className="grid grid-cols-2 gap-4 sm:grid-cols-4">
          {GOAL_KEYS.map((key) => {
            const value = average[key]
            return (
              <div key={key}>
                <dt className="text-muted-foreground text-sm">{t(`nutrient.${key}`)}</dt>
                <dd className="text-2xl font-bold tracking-tight tabular-nums">
                  {incomplete.includes(key) && '≥ '}
                  {value === undefined ? '–' : nutrient(key, value)}
                </dd>
              </div>
            )
          })}
        </dl>
        {partial && <p className="text-muted-foreground text-sm">≥ {t('diary.incomplete')}</p>}
      </CardContent>
    </Card>
  )
}

/** The numbers of the chart for everybody who prefers to read or hear them. */
function DaysTable({ days }: { days: Overview['days'] }) {
  const { t } = useTranslation()
  const { region, nutrient } = useAmounts()
  const show = (value: number | undefined) =>
    value === undefined ? '–' : nutrient('energyKcal', value)
  return (
    <details className="text-sm">
      <summary className="focus-visible:ring-ring/60 w-fit cursor-pointer rounded outline-none focus-visible:ring-[3px]">
        {t('trends.table')}
      </summary>
      <table className="mt-3 w-full">
        <caption className="sr-only">{t('trends.chart')}</caption>
        <thead className="text-muted-foreground border-b text-left">
          <tr>
            <th scope="col" className="py-2 font-medium">
              {t('trends.day')}
            </th>
            <th scope="col" className="py-2 text-right font-medium">
              {t('trends.eaten')}
            </th>
            <th scope="col" className="py-2 text-right font-medium">
              {t('trends.goal')}
            </th>
          </tr>
        </thead>
        <tbody className="divide-y tabular-nums">
          {days.map((day) => (
            <tr key={day.date}>
              <th scope="row" className="py-2 text-left font-normal">
                {formatDay(day.date, region, { day: 'numeric', month: 'short' })}
              </th>
              <td className="py-2 text-right">{show(day.totals.energyKcal)}</td>
              <td className="py-2 text-right">{show(day.goal?.energyKcal)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </details>
  )
}
