import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import type { Day } from '@/api/client'
import { Card, CardContent } from '@/components/ui/card'
import { GOAL_KEYS, MACROS, useAmounts } from '@/lib/amounts'
import { today } from '@/lib/dates'
import { cn } from '@/lib/utils'

const OTHERS = ['fiberG', 'sugarG', 'saturatedFatG', 'saltG'] as const

/** The totals of a day against the target that held on it. */
export function DaySummary({ day }: { day: Day }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const goal = day.target?.goal
  const energy = day.totals.energyKcal ?? 0
  const left = goal && goal.energyKcal - energy
  const others = OTHERS.filter((key) => day.totals[key] !== undefined)
  const partial = [...GOAL_KEYS, ...others].some((key) => day.incomplete.includes(key))
  /** Says that the real sum may be higher, next to the number it is about. */
  const least = (key: string) => (day.incomplete.includes(key) ? '≥ ' : '')
  return (
    <Card>
      <CardContent className="grid gap-5">
        <div className="grid gap-2">
          <h2 className="font-semibold">
            {t(day.date === today() ? 'diary.summary' : 'diary.summaryOf')}
          </h2>
          <p className="text-4xl font-bold tracking-tight tabular-nums">
            {least('energyKcal')}
            {nutrient('energyKcal', energy)}
          </p>
          {goal && left !== undefined ? (
            <>
              <Meter className="h-3" value={energy} goal={goal.energyKcal} />
              <p className="text-muted-foreground text-sm">
                {t('diary.of', {
                  amount: nutrient('energyKcal', energy),
                  goal: nutrient('energyKcal', goal.energyKcal),
                })}
                {' · '}
                {t(left >= 0 ? 'diary.left' : 'diary.over', {
                  amount: nutrient('energyKcal', Math.abs(left)),
                })}
              </p>
            </>
          ) : (
            <p className="text-muted-foreground text-sm">
              {t('diary.noTarget')}{' '}
              <Link to="/targets" className="text-foreground underline underline-offset-2">
                {t('diary.setTarget')}
              </Link>
            </p>
          )}
        </div>
        <dl className="grid grid-cols-3 gap-4 text-sm">
          {MACROS.map((key) => (
            <div key={key} className="grid content-start gap-1">
              <dt className="text-muted-foreground">{t(`nutrient.${key}`)}</dt>
              <dd className="grid gap-1.5">
                <span className="font-semibold tabular-nums">
                  {least(key)}
                  {goal
                    ? t('diary.of', {
                        amount: nutrient(key, day.totals[key] ?? 0),
                        goal: nutrient(key, goal[key]),
                      })
                    : nutrient(key, day.totals[key] ?? 0)}
                </span>
                {goal && <Meter value={day.totals[key] ?? 0} goal={goal[key]} />}
              </dd>
            </div>
          ))}
        </dl>
        {others.length > 0 && (
          <details className="text-sm">
            <summary className="focus-visible:ring-ring/60 w-fit cursor-pointer rounded outline-none focus-visible:ring-[3px]">
              {t('diary.more')}
            </summary>
            <dl className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-4">
              {others.map((key) => (
                <div key={key}>
                  <dt className="text-muted-foreground">{t(`nutrient.${key}`)}</dt>
                  <dd className="font-semibold tabular-nums">
                    {least(key)}
                    {nutrient(key, day.totals[key] ?? 0)}
                  </dd>
                </div>
              ))}
            </dl>
          </details>
        )}
        {partial && <p className="text-muted-foreground text-sm">≥ {t('diary.incomplete')}</p>}
      </CardContent>
    </Card>
  )
}

/** The words beside it say the same, so screen readers skip it. */
function Meter({ value, goal, className }: { value: number; goal: number; className?: string }) {
  const share = goal > 0 ? Math.min(value / goal, 1) : 1
  return (
    <div aria-hidden className={cn('bg-muted h-1.5 overflow-hidden rounded-full', className)}>
      <div
        className="from-primary to-primary-end h-full rounded-full bg-linear-to-r"
        style={{ width: `${share * 100}%` }}
      />
    </div>
  )
}
