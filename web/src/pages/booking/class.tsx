import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router'
import {
  useAddPerson,
  useAttended,
  useCallOff,
  useCheckIn,
  useClass,
  useClassList,
  useCompleteClass,
  useRemovePerson,
} from '@/api/booking'
import type { GymClass, ListEntry } from '@/api/client'
import { useNames } from '@/api/tenant'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatHours, formatInstant, isPast } from '@/lib/times'
import { useActive } from '@/tenancy/active'

/** For staff: who comes to a class, and who is there. */
export function ClassPage() {
  const { t } = useTranslation()
  const { id = '' } = useParams()
  const { may } = useActive()
  if (!may('bookings:manage')) {
    return <PageHeading title={t('classList.title')} text={t('problem.forbidden')} />
  }
  return <ClassForStaff id={id} />
}

function ClassForStaff({ id }: { id: string }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const gymClass = useClass(id)
  if (gymClass.isPending) return <Loading />
  if (!gymClass.data) {
    return <LoadError error={gymClass.error} retry={() => void gymClass.refetch()} />
  }
  const { name, place, instructor, startsAt, endsAt, timeZone, status } = gymClass.data
  const { capacity, taken, waiting } = gymClass.data
  const when = `${formatInstant(startsAt, timeZone, region, { dateStyle: 'full' })}, ${formatHours(startsAt, endsAt, timeZone, region)}`
  const open = status === 'SCHEDULED'
  return (
    <>
      <PageHeading title={name} text={when} />
      <div className="grid max-w-3xl gap-6">
        <p>
          {[place, instructor].filter(Boolean).join(' · ')}
          <span className="text-muted-foreground block">
            {t(`classList.${status}`)} {t('classList.seats', { taken, capacity, waiting })}
          </span>
        </p>
        {open && <CheckIn />}
        <People gymClass={gymClass.data} />
        {open && <Closing gymClass={gymClass.data} />}
      </div>
    </>
  )
}

function CheckIn() {
  const { t } = useTranslation()
  const checkIn = useCheckIn()
  const [code, setCode] = useState('')
  const [checked, setChecked] = useState(false)
  const person = checkIn.data?.personId
  const names = useNames(person ? [person] : [])
  return (
    <FormCard
      title={t('checkIn.title')}
      action={t('checkIn.action')}
      sending={{ ...checkIn, isSuccess: false }}
      onSubmit={() => {
        setChecked(true)
        if (!code.trim()) return
        checkIn.mutate(code.trim(), {
          onSuccess: () => {
            setCode('')
            setChecked(false)
          },
        })
      }}
    >
      <Field
        label={t('checkIn.code')}
        className="max-w-60"
        autoCapitalize="characters"
        maxLength={20}
        value={code}
        error={checked && !code.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setCode(event.target.value)
        }}
      />
      <p role="status" className="text-sm font-semibold empty:hidden">
        {person && t('checkIn.done', { name: names.data?.get(person) ?? t('classList.unknown') })}
      </p>
    </FormCard>
  )
}

const TO_COME = ['PAYING', 'BOOKED', 'WAITING'] as ListEntry['status'][]

function People({ gymClass }: { gymClass: GymClass }) {
  const { t } = useTranslation()
  const list = useClassList(gymClass.id)
  const names = useNames((list.data ?? []).map(({ personId }) => personId))
  const attended = useAttended()
  const remove = useRemovePerson()
  const add = useAddPerson(gymClass.id)
  if (list.isPending) return <Loading />
  if (!list.data) return <LoadError error={list.error} retry={() => void list.refetch()} />
  const open = gymClass.status === 'SCHEDULED'
  const busy = attended.isPending || remove.isPending
  return (
    <section aria-label={t('classList.people')} className="grid gap-3">
      <h2 className="font-semibold">{t('classList.people')}</h2>
      <Problem error={attended.error ?? remove.error ?? names.error} />
      <Card>
        {list.data.length === 0 && (
          <p className="text-muted-foreground p-5 text-sm">{t('classList.empty')}</p>
        )}
        <ul className="divide-y">
          {list.data.map(({ id, personId, status }) => {
            const name = names.data?.get(personId) ?? t('classList.unknown')
            return (
              <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <span className="grid min-w-40 flex-1">
                  <span className="font-medium wrap-anywhere">{name}</span>
                  <span className="text-muted-foreground text-sm">
                    {t(`classes.booking.${status}`)}
                  </span>
                </span>
                {open && status === 'BOOKED' && (
                  <Button
                    aria-label={t('classList.thereName', { name })}
                    disabled={busy}
                    onClick={() => {
                      attended.mutate(id)
                    }}
                  >
                    {t('classList.there')}
                  </Button>
                )}
                {open && TO_COME.includes(status) && !isPast(gymClass.startsAt) && (
                  <ConfirmButton
                    label={t('members.removeName', { name })}
                    question={t('classList.removeQuestion', { name })}
                    disabled={busy}
                    onConfirm={() => {
                      remove.mutate(id)
                    }}
                  >
                    {t('members.remove')}
                  </ConfirmButton>
                )}
              </li>
            )
          })}
        </ul>
      </Card>
      {open && !isPast(gymClass.endsAt) && (
        <Card>
          <CardContent className="grid gap-3">
            <PersonPicker
              label={t('classList.add')}
              disabled={add.isPending}
              onPick={({ personId }) => {
                add.mutate(personId)
              }}
            />
            <Problem error={add.error} />
          </CardContent>
        </Card>
      )}
    </section>
  )
}

function Closing({ gymClass: { id, startsAt } }: { gymClass: GymClass }) {
  const { t } = useTranslation()
  const { may } = useActive()
  const complete = useCompleteClass()
  const callOff = useCallOff()
  return (
    <div className="grid gap-3">
      <div className="flex flex-wrap gap-3">
        {isPast(startsAt) ? (
          <ConfirmButton
            label={t('classList.close')}
            question={t('classList.closeQuestion')}
            disabled={complete.isPending}
            onConfirm={() => {
              complete.mutate(id)
            }}
          >
            {t('classList.close')}
          </ConfirmButton>
        ) : (
          may('classes:manage') && (
            <ConfirmButton
              label={t('classList.callOff')}
              question={t('classList.callOffQuestion')}
              disabled={callOff.isPending}
              onConfirm={() => {
                callOff.mutate(id)
              }}
            >
              {t('classList.callOff')}
            </ConfirmButton>
          )
        )}
      </div>
      <Problem error={complete.error ?? callOff.error} />
    </div>
  )
}
