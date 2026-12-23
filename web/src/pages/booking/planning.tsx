import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import {
  useClassTypes,
  useEndWeeklyClass,
  usePlaces,
  usePlan,
  useWeeklyClasses,
} from '@/api/booking'
import type { ClassType, Place, PlanWeeklyClass } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, today } from '@/lib/dates'
import { useActive } from '@/tenancy/active'

type Weekday = PlanWeeklyClass['day']
const WEEKDAYS: Weekday[] = [
  'MONDAY',
  'TUESDAY',
  'WEDNESDAY',
  'THURSDAY',
  'FRIDAY',
  'SATURDAY',
  'SUNDAY',
]
const weekdayOf = (date: string) =>
  WEEKDAYS[(new Date(`${date}T00:00:00Z`).getUTCDay() + 6) % 7] ?? 'MONDAY'
/** A date with that weekday, to write its name. */
const example = (day: Weekday) => `2026-06-0${WEEKDAYS.indexOf(day) + 1}`

export function PlanningPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('classes:manage')) {
    return <PageHeading title={t('planning.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('planning.title')} text={t('planning.text')} />
      <div className="grid max-w-3xl gap-6">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/planning/setup">{t('planning.toSetup')}</Link>
        </Button>
        <NewClass />
        <WeeklyPlan />
      </div>
    </>
  )
}

function NewClass() {
  const { t } = useTranslation()
  const places = usePlaces()
  const types = useClassTypes()
  if (places.isPending || types.isPending) return <Loading />
  if (!places.data || !types.data) {
    const failed = places.data ? types : places
    if (failed.error) {
      return <LoadError error={failed.error} retry={() => void failed.refetch()} />
    }
    return null
  }
  if (types.data.length === 0 || !places.data.some(({ rooms }) => rooms.length > 0)) {
    return (
      <Card>
        <p className="text-muted-foreground p-5">{t('planning.first')}</p>
      </Card>
    )
  }
  return <ClassForm places={places.data} types={types.data} />
}

function ClassForm({ places, types }: { places: Place[]; types: ClassType[] }) {
  const { t } = useTranslation()
  const plan = usePlan()
  const [weekly, setWeekly] = useState(true)
  const [typeId, setTypeId] = useState(types[0]?.id ?? '')
  const rooms = places.flatMap(({ name, rooms: of }) =>
    of.map((room) => ({ id: room.id, name: `${name}, ${room.name}` })),
  )
  const [roomId, setRoomId] = useState(rooms[0]?.id ?? '')
  const [date, setDate] = useState(today())
  const [until, setUntil] = useState('')
  const [time, setTime] = useState('')
  const [instructor, setInstructor] = useState<{ personId: string; name: string }>()
  const [checked, setChecked] = useState(false)
  const right = { date: isDay(date), time: time !== '', until: until === '' || until >= date }
  const wrong = (field: keyof typeof right, message: string) =>
    checked && !right[field] ? message : undefined
  return (
    <FormCard
      title={t('planning.new')}
      action={t('planning.plan')}
      sending={plan}
      onSubmit={() => {
        setChecked(true)
        if (!right.date || !right.time || !right.until) return
        const what = { typeId, roomId, time, ...(instructor && { instructor }) }
        plan.mutate(
          weekly
            ? { weekly: { ...what, day: weekdayOf(date), from: date, ...(until && { until }) } }
            : { once: { ...what, date } },
          {
            onSuccess: () => {
              setTime('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <Choice
          label={t('planning.type')}
          value={typeId}
          onChange={(event) => {
            setTypeId(event.target.value)
          }}
        >
          {types.map(({ id, name }) => (
            <option key={id} value={id}>
              {name}
            </option>
          ))}
        </Choice>
        <Choice
          label={t('planning.room')}
          value={roomId}
          onChange={(event) => {
            setRoomId(event.target.value)
          }}
        >
          {rooms.map(({ id, name }) => (
            <option key={id} value={id}>
              {name}
            </option>
          ))}
        </Choice>
        <Choice
          label={t('planning.repeat')}
          value={weekly ? 'weekly' : 'once'}
          onChange={(event) => {
            setWeekly(event.target.value === 'weekly')
          }}
        >
          <option value="weekly">{t('planning.weekly')}</option>
          <option value="once">{t('planning.once')}</option>
        </Choice>
        <Field
          type="time"
          label={t('planning.time')}
          value={time}
          error={wrong('time', t('form.required'))}
          onChange={(event) => {
            setTime(event.target.value)
          }}
        />
        <Field
          type="date"
          label={t(weekly ? 'planning.from' : 'planning.date')}
          value={date}
          error={wrong('date', t('form.required'))}
          onChange={(event) => {
            setDate(event.target.value)
          }}
        />
        {weekly && (
          <Field
            type="date"
            label={t('planning.until')}
            value={until}
            error={wrong('until', t('planning.untilWrong'))}
            onChange={(event) => {
              setUntil(event.target.value)
            }}
          />
        )}
      </div>
      {instructor ? (
        <p className="flex flex-wrap items-center gap-3 text-sm">
          {t('planning.with', { name: instructor.name })}
          <Button
            variant="outline"
            onClick={() => {
              setInstructor(undefined)
            }}
          >
            {t('planning.noInstructor')}
          </Button>
        </p>
      ) : (
        <PersonPicker
          label={t('planning.instructor')}
          onPick={({ personId, name, email }) => {
            // Everybody sees this name, so an address only as far as its first part.
            const shown = name ?? email.split('@')[0] ?? ''
            setInstructor({ personId, name: shown.slice(0, 80) })
          }}
        />
      )}
    </FormCard>
  )
}

function WeeklyPlan() {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const plan = useWeeklyClasses()
  const end = useEndWeeklyClass()
  if (plan.isPending) return <Loading />
  if (!plan.data) return <LoadError error={plan.error} retry={() => void plan.refetch()} />
  const inOrder = [...plan.data].sort(
    (a, b) => WEEKDAYS.indexOf(a.day) - WEEKDAYS.indexOf(b.day) || a.time.localeCompare(b.time),
  )
  return (
    <section aria-label={t('planning.list')} className="grid gap-3">
      <h2 className="font-semibold">{t('planning.list')}</h2>
      <Problem error={end.error} />
      <Card>
        {inOrder.length === 0 && (
          <p className="text-muted-foreground p-5 text-sm">{t('planning.empty')}</p>
        )}
        <ul className="divide-y">
          {inOrder.map(({ id, name, day, time, place, room, instructor, from, until }) => {
            const when = `${formatDay(example(day), region, { weekday: 'long' })} ${time}`
            const what = `${name}, ${when}`
            return (
              <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <span className="grid min-w-48 flex-1 text-sm">
                  <span className="text-base font-medium wrap-anywhere">{name}</span>
                  {when}
                  <span className="text-muted-foreground wrap-anywhere">
                    {[place, room, instructor?.name].filter(Boolean).join(' · ')}
                  </span>
                  <span className="text-muted-foreground">
                    {until
                      ? t('planning.period', {
                          from: formatDay(from, region, { dateStyle: 'medium' }),
                          until: formatDay(until, region, { dateStyle: 'medium' }),
                        })
                      : t('planning.since', {
                          from: formatDay(from, region, { dateStyle: 'medium' }),
                        })}
                  </span>
                </span>
                <ConfirmButton
                  label={t('planning.endName', { what })}
                  question={t('planning.endQuestion', { what })}
                  disabled={end.isPending}
                  onConfirm={() => {
                    end.mutate(id)
                  }}
                >
                  {t('planning.end')}
                </ConfirmButton>
              </li>
            )
          })}
        </ul>
      </Card>
    </section>
  )
}
