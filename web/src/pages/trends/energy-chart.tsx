import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Overview } from '@/api/client'
import { useAmounts } from '@/lib/amounts'
import { formatDay, plusDays } from '@/lib/dates'

const WIDTH = 640
const HEIGHT = 220
const LEFT = 60
const TOP = 12
const BOTTOM = 28
const FLOOR = HEIGHT - BOTTOM

/** A round number at or above the highest value, so that the grid has round steps. */
export function ceilingOf(most: number): number {
  const step = 10 ** Math.floor(Math.log10(Math.max(most, 1)))
  return ([1, 2, 3, 4, 5, 6, 8, 10].find((n) => n * step >= most) ?? 10) * step
}

const daysBetween = (from: string, to: string) => {
  const days = [from]
  for (let day = from; day < to;) {
    day = plusDays(day, 1)
    days.push(day)
  }
  return days
}

/** One bar per day and the target as a line. A day without entries stays empty: it is not zero. */
export function EnergyChart({
  from,
  to,
  days,
}: {
  from: string
  to: string
  days: Overview['days']
}) {
  const { t } = useTranslation()
  const { region, plain, nutrient } = useAmounts()
  const [shown, setShown] = useState<string>()
  const known = new Map(days.map((day) => [day.date, day]))
  const all = daysBetween(from, to)
  const top = ceilingOf(
    Math.max(
      ...days.flatMap(({ totals, goal }) => [totals.energyKcal ?? 0, goal?.energyKcal ?? 0]),
    ),
  )
  const y = (value: number) => FLOOR - (value / top) * (FLOOR - TOP)
  const slot = (WIDTH - LEFT) / all.length
  const bar = Math.min(slot - 2, 36)
  const every = Math.ceil(all.length / 7)
  const active = shown === undefined ? undefined : known.get(shown)
  const short = (date: string) => formatDay(date, region, { day: 'numeric', month: 'short' })

  return (
    <figure className="grid gap-3">
      <figcaption className="flex flex-wrap items-center gap-x-5 gap-y-1">
        <span className="font-semibold">{t('trends.chart')}</span>
        <span className="text-muted-foreground flex items-center gap-2 text-sm">
          <span aria-hidden className="bg-primary size-3 rounded-sm" />
          {t('trends.eaten')}
        </span>
        <span className="text-muted-foreground flex items-center gap-2 text-sm">
          <span aria-hidden className="border-foreground w-4 border-t-2 border-dashed" />
          {t('trends.goal')}
        </span>
      </figcaption>
      {/* The table below says the same in words. */}
      <svg
        aria-hidden
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        className="w-full max-w-4xl"
        onPointerLeave={() => {
          setShown(undefined)
        }}
      >
        {[0, top / 2, top].map((value) => (
          <g key={value}>
            <line x1={LEFT} x2={WIDTH} y1={y(value)} y2={y(value)} className="stroke-border" />
            <text
              x={LEFT - 8}
              y={y(value)}
              dominantBaseline="middle"
              textAnchor="end"
              className="fill-muted-foreground text-[20px] sm:text-[12px] tabular-nums"
            >
              {plain(value, 0)}
            </text>
          </g>
        ))}
        {all.map((date, position) => {
          const day = known.get(date)
          const energy = day?.totals.energyKcal
          const goal = day?.goal?.energyKcal
          const x = LEFT + position * slot
          const height = energy === undefined ? 0 : FLOOR - y(energy)
          const round = Math.min(4, height, bar / 2)
          const left = x + (slot - bar) / 2
          return (
            <g key={date}>
              {height > 0 && (
                <path
                  className={shown && shown !== date ? 'fill-primary/50' : 'fill-primary'}
                  d={`M${left},${FLOOR} v${round - height} q0,${-round} ${round},${-round} h${bar - 2 * round} q${round},0 ${round},${round} v${height - round} z`}
                />
              )}
              {goal !== undefined && (
                <line
                  x1={x}
                  x2={x + slot}
                  y1={y(goal)}
                  y2={y(goal)}
                  strokeWidth={2}
                  strokeDasharray="5 3"
                  className="stroke-foreground"
                />
              )}
              {position % every === 0 && (
                <text
                  x={x + slot / 2}
                  y={HEIGHT - 6}
                  textAnchor="middle"
                  className="fill-muted-foreground text-[20px] sm:text-[12px]"
                >
                  {short(date)}
                </text>
              )}
              {/* Larger than the bar, so that a finger finds it. */}
              <rect
                x={x}
                y={0}
                width={slot}
                height={HEIGHT}
                fill="transparent"
                onPointerEnter={() => {
                  setShown(date)
                }}
                onPointerDown={() => {
                  setShown(date)
                }}
              />
            </g>
          )
        })}
      </svg>
      <p aria-hidden className="min-h-5 text-sm tabular-nums">
        {active && (
          <>
            <span className="font-semibold">{short(active.date)}</span> {t('trends.eaten')}:{' '}
            {nutrient('energyKcal', active.totals.energyKcal ?? 0)}
            {active.goal?.energyKcal !== undefined &&
              ` · ${t('trends.goal')}: ${nutrient('energyKcal', active.goal.energyKcal)}`}
          </>
        )}
      </p>
    </figure>
  )
}
