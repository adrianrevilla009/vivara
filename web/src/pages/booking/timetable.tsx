import { IconChevronLeft, IconChevronRight } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import { useClasses } from '@/api/booking'
import { ClassCard } from '@/components/booking/class-card'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, plusDays, today } from '@/lib/dates'
import { startOf } from '@/lib/times'
import { cn } from '@/lib/utils'

const WEEK = [0, 1, 2, 3, 4, 5, 6]

/** The Monday of the week a day is in. */
const mondayOf = (date: string) =>
  plusDays(date, -((new Date(`${date}T00:00:00Z`).getUTCDay() + 6) % 7))

export function TimetablePage() {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { date: wanted } = useParams()
  const date = isDay(wanted) ? wanted : today()
  const classes = useClasses(startOf(date), startOf(plusDays(date, 1)))
  return (
    <>
      <PageHeading title={t('timetable.title')} text={t('timetable.text')} />
      <div className="grid gap-4">
        <Week date={date} />
        <h2 className="font-semibold">{formatDay(date, region)}</h2>
        {classes.isPending && <Loading />}
        {classes.isError && !classes.data && (
          <LoadError error={classes.error} retry={() => void classes.refetch()} />
        )}
        {classes.data && <Problem error={classes.error} />}
        {classes.data && (
          <Card>
            {classes.data.length === 0 ? (
              <p className="text-muted-foreground p-10 text-center">{t('timetable.empty')}</p>
            ) : (
              <ul className="divide-y">
                {classes.data.map((gymClass) => (
                  <ClassCard key={gymClass.id} gymClass={gymClass} />
                ))}
              </ul>
            )}
          </Card>
        )}
      </div>
    </>
  )
}

function Week({ date }: { date: string }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const monday = mondayOf(date)
  const step = (days: number, label: string, icon: typeof IconChevronLeft) => {
    const Icon = icon
    return (
      <Button asChild variant="ghost" size="icon" className="max-sm:w-8">
        <Link to={`/timetable/${plusDays(date, days)}`} aria-label={label}>
          <Icon aria-hidden className="size-5" />
        </Link>
      </Button>
    )
  }
  return (
    <nav aria-label={t('timetable.week')} className="flex max-w-2xl items-center gap-1">
      {step(-7, t('timetable.previous'), IconChevronLeft)}
      <ol className="grid flex-1 grid-cols-7 gap-1">
        {WEEK.map((days) => {
          const day = plusDays(monday, days)
          return (
            <li key={day}>
              <Link
                to={`/timetable/${day}`}
                aria-current={day === date ? 'date' : undefined}
                className={cn(
                  'focus-visible:ring-ring/60 grid min-h-12 place-items-center rounded-xl py-1.5 text-sm outline-none focus-visible:ring-[3px]',
                  day === date
                    ? 'bg-linear-to-r from-primary to-primary-end text-primary-foreground font-semibold'
                    : 'hover:bg-card',
                  day === today() && day !== date && 'ring-border ring-1',
                )}
              >
                <span className="sr-only">{formatDay(day, region)}</span>
                <span aria-hidden>{formatDay(day, region, { weekday: 'narrow' })}</span>
                <span aria-hidden className="tabular-nums">
                  {formatDay(day, region, { day: 'numeric' })}
                </span>
              </Link>
            </li>
          )
        })}
      </ol>
      {step(7, t('timetable.next'), IconChevronRight)}
    </nav>
  )
}
