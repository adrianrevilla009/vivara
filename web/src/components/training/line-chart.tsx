import { useState, type PointerEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useAmounts } from '@/lib/amounts'
import { formatDay } from '@/lib/dates'

export interface Point {
  on: string
  value: number
}

const WIDTH = 640
const HEIGHT = 220
const LEFT = 84
const RIGHT = 14
const TOP = 12
const FLOOR = HEIGHT - 30

/** Three round numbers that hold all values; a line need not start at zero. */
export function scaleOf(values: number[]): [number, number, number] {
  const [least, most] = [Math.min(...values), Math.max(...values)]
  const rough = Math.max(most - least, Math.abs(most) * 0.02, 1e-6) / 2
  const power = 10 ** Math.floor(Math.log10(rough))
  const steps = [1, 2, 2.5, 5, 10, 20, 25].map((n) => n * power)
  const fits = (step: number) => Math.floor(least / step) * step + 2 * step >= most
  const step = steps.find((one) => one >= rough && fits(one)) ?? 50 * power
  const low = Math.floor(least / step) * step
  return [low, low + step, low + 2 * step]
}

const dayNumber = (on: string) => Date.parse(`${on}T00:00:00Z`)

/** How one number changed over time. The table says the same in words. */
export function LineChart({
  title,
  points,
  format,
}: {
  title: string
  points: Point[]
  format: (value: number) => string
}) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const [near, setNear] = useState<number>()
  const [first, last] = [points[0], points.at(-1)]
  if (!first || !last) return null
  const scale = scaleOf(points.map(({ value }) => value))
  const [low, , high] = scale
  const [from, to] = [dayNumber(first.on), dayNumber(last.on)]
  const x = (on: string) =>
    from === to
      ? (LEFT + WIDTH - RIGHT) / 2
      : LEFT + ((dayNumber(on) - from) / (to - from)) * (WIDTH - LEFT - RIGHT)
  const y = (value: number) => FLOOR - ((value - low) / (high - low)) * (FLOOR - TOP)
  const short = (on: string) =>
    formatDay(on, region, { day: 'numeric', month: 'short', year: 'numeric' })
  const active = near === undefined ? undefined : points[near]
  const follow = (event: PointerEvent<SVGSVGElement>) => {
    const box = event.currentTarget.getBoundingClientRect()
    const at = ((event.clientX - box.left) / box.width) * WIDTH
    const gaps = points.map(({ on }) => Math.abs(x(on) - at))
    setNear(gaps.indexOf(Math.min(...gaps)))
  }
  return (
    <figure className="grid gap-3">
      <figcaption className="flex flex-wrap items-baseline gap-x-4">
        <span className="font-semibold">{title}</span>
        <span aria-hidden className="text-sm tabular-nums">
          {format((active ?? last).value)}{' '}
          <span className="text-muted-foreground">{short((active ?? last).on)}</span>
        </span>
      </figcaption>
      <svg
        aria-hidden
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        className="w-full max-w-4xl touch-pan-y"
        onPointerMove={follow}
        onPointerDown={follow}
        onPointerLeave={() => {
          setNear(undefined)
        }}
      >
        {scale.map((value) => (
          <g key={value}>
            <line
              x1={LEFT}
              x2={WIDTH - RIGHT}
              y1={y(value)}
              y2={y(value)}
              className="stroke-border"
            />
            <text
              x={LEFT - 8}
              y={y(value)}
              dominantBaseline="middle"
              textAnchor="end"
              className="fill-muted-foreground text-[18px] tabular-nums sm:text-[12px]"
            >
              {format(value)}
            </text>
          </g>
        ))}
        {(from === to ? [first] : [first, last]).map(({ on }, index, ends) => (
          <text
            key={on}
            x={x(on)}
            y={HEIGHT - 6}
            textAnchor={ends.length === 1 ? 'middle' : index === 0 ? 'start' : 'end'}
            className="fill-muted-foreground text-[18px] sm:text-[12px]"
          >
            {short(on)}
          </text>
        ))}
        {active && (
          <line
            x1={x(active.on)}
            x2={x(active.on)}
            y1={TOP}
            y2={FLOOR}
            className="stroke-muted-foreground"
          />
        )}
        <polyline
          points={points.map(({ on, value }) => `${x(on)},${y(value)}`).join(' ')}
          fill="none"
          strokeWidth={2}
          strokeLinejoin="round"
          strokeLinecap="round"
          className="stroke-ring"
        />
        {/* A dot for every point only while they do not melt into the line. */}
        {(points.length <= 40 ? points : [last]).map(({ on, value }) => (
          <circle
            key={on}
            cx={x(on)}
            cy={y(value)}
            r={4}
            strokeWidth={2}
            className="fill-ring stroke-card"
          />
        ))}
        {active && (
          <circle
            cx={x(active.on)}
            cy={y(active.value)}
            r={6}
            strokeWidth={2}
            className="fill-ring stroke-card"
          />
        )}
      </svg>
      <details className="text-sm">
        <summary className="focus-visible:ring-ring/60 w-fit cursor-pointer rounded outline-none focus-visible:ring-[3px]">
          {t('trends.table')}
        </summary>
        <table className="mt-3 w-full max-w-md">
          <caption className="sr-only">{title}</caption>
          <thead className="text-muted-foreground border-b text-left">
            <tr>
              <th scope="col" className="py-2 font-medium">
                {t('trends.day')}
              </th>
              <th scope="col" className="py-2 text-right font-medium">
                {t('training.value')}
              </th>
            </tr>
          </thead>
          <tbody className="divide-y tabular-nums">
            {points.toReversed().map(({ on, value }) => (
              <tr key={on}>
                <th scope="row" className="py-2 text-left font-normal">
                  {short(on)}
                </th>
                <td className="py-2 text-right">{format(value)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </figure>
  )
}
