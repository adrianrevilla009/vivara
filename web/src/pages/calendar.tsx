import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { isOver, useAppointments } from '@/api/appointments'
import { useMyBookings } from '@/api/booking'
import { useOverview } from '@/api/nutrition'
import { useMyPrograms, useWods, useWorkouts } from '@/api/training'
import { holds } from '@/components/booking/class-card'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { useWeek, WeekPicker } from '@/components/training/week-picker'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay, plusDays, today } from '@/lib/dates'
import { formatInstant } from '@/lib/times'
import { useActive } from '@/tenancy/active'

interface Happening {
  key: string
  on: string
  /** An instant; things without one come first. */
  at?: string
  kind: 'class' | 'appointment' | 'workout' | 'session' | 'wod' | 'meals'
  title: string
  to: string
}

/** Everything of a week on one page. Each service tells its part, and a part that is away is said. */
export function CalendarPage() {
  const { t } = useTranslation()
  const { region, nutrient } = useAmounts()
  const { person } = useActive()
  const { from, to } = useWeek()
  const bookings = useMyBookings()
  const appointments = useAppointments()
  const workouts = useWorkouts(from, to)
  const programs = useMyPrograms()
  const wods = useWods(from, to)
  const overview = useOverview(from, to)
  const parts = [bookings, appointments, workouts, programs, wods, overview]
  const missing = parts.find(({ isError, data }) => isError && !data)
  const localDay = (instant: string) => today(new Date(instant))
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone

  const all: Happening[] = [
    ...(bookings.data ?? []).filter(holds).map(({ id, name, startsAt }) => ({
      key: `class ${id}`,
      on: localDay(startsAt),
      at: startsAt,
      kind: 'class' as const,
      title: name,
      to: `/classes/${id}`,
    })),
    ...(appointments.data ?? [])
      .filter((one) => !isOver(one) || one.status === 'ENDED')
      .map(({ id, title, startsAt, professional, client }) => ({
        key: `appointment ${id}`,
        on: localDay(startsAt),
        at: startsAt,
        kind: 'appointment' as const,
        title: t('appointments.with', {
          title,
          name: professional.personId === person ? client.name : professional.name,
        }),
        to: `/appointments/${id}`,
      })),
    ...(programs.data ?? []).flatMap((program) =>
      program.sessions.flatMap(({ on, done, title }, place) =>
        done
          ? [] // the workout is there
          : [
              {
                key: `session ${program.id} ${place}`,
                on,
                kind: 'session' as const,
                title,
                to: `/training/log?program=${program.id}&session=${place}`,
              },
            ],
      ),
    ),
    ...(wods.data ?? []).map(({ id, on, title }) => ({
      key: `wod ${id}`,
      on,
      kind: 'wod' as const,
      title,
      to: `/training/wods/${on}`,
    })),
    ...(workouts.data ?? []).map(({ id, on, title }) => ({
      key: `workout ${id}`,
      on,
      kind: 'workout' as const,
      title,
      to: `/training/workouts/${id}`,
    })),
    ...(overview.data?.days ?? []).map(({ date, totals }) => ({
      key: `meals ${date}`,
      on: date,
      kind: 'meals' as const,
      title: nutrient('energyKcal', totals.energyKcal ?? 0),
      to: `/diary/${date}`,
    })),
  ]
  const days = [0, 1, 2, 3, 4, 5, 6].map((n) => plusDays(from, n))
  return (
    <>
      <PageHeading title={t('calendar.title')} text={t('calendar.text')} />
      <div className="grid gap-4">
        <WeekPicker at="/calendar" from={from} to={to} />
        {parts.some(({ isPending }) => isPending) && <Loading />}
        {missing?.error && (
          <LoadError
            error={missing.error}
            retry={() => {
              for (const part of parts) if (part.isError) void part.refetch()
            }}
          />
        )}
        <ol className="grid gap-3">
          {days.map((day) => {
            const those = all
              .filter(({ on }) => on === day)
              .sort((a, b) => (a.at ?? '').localeCompare(b.at ?? ''))
            return (
              <li key={day}>
                <Card className={day === today() ? 'border-ring' : ''}>
                  <CardContent className="grid gap-3 sm:grid-cols-[12rem_1fr]">
                    <h3 className="font-semibold">
                      {formatDay(day, region)}
                      {day === today() && (
                        <span className="text-muted-foreground block text-sm font-normal">
                          {t('calendar.today')}
                        </span>
                      )}
                    </h3>
                    {those.length === 0 ? (
                      <p className="text-muted-foreground text-sm">{t('calendar.free')}</p>
                    ) : (
                      <ul className="grid gap-2 text-sm">
                        {those.map((one) => (
                          <li key={one.key} className="flex items-baseline gap-3">
                            <span className="text-muted-foreground w-24 shrink-0">
                              {t(`calendar.kinds.${one.kind}`)}
                            </span>
                            <Link
                              to={one.to}
                              className="focus-visible:ring-ring/60 min-w-0 rounded underline underline-offset-4 outline-none wrap-anywhere focus-visible:ring-[3px]"
                            >
                              {one.at &&
                                `${formatInstant(one.at, here, region, { timeStyle: 'short' })} `}
                              {one.title}
                            </Link>
                          </li>
                        ))}
                      </ul>
                    )}
                  </CardContent>
                </Card>
              </li>
            )
          })}
        </ol>
      </div>
    </>
  )
}
