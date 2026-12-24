import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import {
  useBookAppointment,
  useOffer,
  useProfessionals,
  useSlots,
  type Booking,
} from '@/api/appointments'
import type { Member } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay, today } from '@/lib/dates'
import { formatInstant } from '@/lib/times'
import { useActive } from '@/tenancy/active'

export function BookAppointmentPage() {
  const { t } = useTranslation()
  const { person, may } = useActive()
  const professionals = useProfessionals()
  const [chosen, setChosen] = useState<string>()
  // Nobody has an appointment with themselves.
  const others = professionals.data?.filter(({ personId }) => personId !== person) ?? []
  const professional = chosen ?? others[0]?.personId
  return (
    <>
      <PageHeading title={t('bookAppointment.title')} text={t('bookAppointment.text')} />
      <div className="grid max-w-3xl gap-6">
        {professionals.isPending && <Loading />}
        {professionals.isError && !professionals.data && (
          <LoadError error={professionals.error} retry={() => void professionals.refetch()} />
        )}
        {professionals.data && others.length === 0 && (
          <Card>
            <p className="text-muted-foreground p-10 text-center">{t('bookAppointment.nobody')}</p>
          </Card>
        )}
        {professional && (
          <>
            <Choice
              label={t('bookAppointment.professional')}
              value={professional}
              onChange={(event) => {
                setChosen(event.target.value)
              }}
            >
              {others.map(({ personId, name, title, minutes }) => (
                <option key={personId} value={personId}>
                  {t('bookAppointment.option', { name, title, minutes })}
                </option>
              ))}
            </Choice>
            <Slots key={professional} professional={professional} />
          </>
        )}
        {may('appointments:manage') && may('members:read') && <ForClient />}
      </div>
    </>
  )
}

function useBookAndGo() {
  const navigate = useNavigate()
  const book = useBookAppointment()
  const send = (booking: Booking) => {
    book.mutate(booking, { onSuccess: (id) => void navigate(`/appointments/${id}`) })
  }
  return { book, send }
}

function Slots({ professional }: { professional: string }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const slots = useSlots(professional)
  const { book, send } = useBookAndGo()
  const [date, setDate] = useState<string>()
  const [startsAt, setStartsAt] = useState<string>()
  if (slots.isPending) return <Loading />
  if (!slots.data) return <LoadError error={slots.error} retry={() => void slots.refetch()} />
  // A slot that somebody else took while the page was open is gone.
  const free = slots.data.items
  const days = [...new Set(free.map((slot) => today(new Date(slot))))]
  const day = date && days.includes(date) ? date : days[0]
  if (!day) {
    return (
      <Card>
        <p className="text-muted-foreground p-10 text-center">{t('bookAppointment.noSlots')}</p>
      </Card>
    )
  }
  const chosen = startsAt && free.includes(startsAt) ? startsAt : undefined
  const time = { hour: 'numeric', minute: '2-digit' } as const
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone
  return (
    <Card>
      <CardContent className="grid gap-5">
        <Choice
          label={t('bookAppointment.day')}
          value={day}
          onChange={(event) => {
            setDate(event.target.value)
            setStartsAt(undefined)
          }}
        >
          {days.map((one) => (
            <option key={one} value={one}>
              {formatDay(one, region)}
            </option>
          ))}
        </Choice>
        <fieldset className="grid gap-2">
          <legend className="mb-2 text-sm font-medium">{t('bookAppointment.time')}</legend>
          <div className="grid grid-cols-3 gap-2 sm:grid-cols-5">
            {free
              .filter((slot) => today(new Date(slot)) === day)
              .map((slot) => (
                <label
                  key={slot}
                  className="has-checked:bg-primary has-checked:text-primary-foreground has-focus-visible:ring-ring/60 grid min-h-11 cursor-pointer place-items-center rounded-xl border text-sm tabular-nums has-focus-visible:ring-[3px]"
                >
                  <input
                    type="radio"
                    name="slot"
                    className="sr-only"
                    checked={slot === chosen}
                    onChange={() => {
                      setStartsAt(slot)
                    }}
                  />
                  {formatInstant(slot, here, region, time)}
                </label>
              ))}
          </div>
        </fieldset>
        <Problem error={book.error} />
        <Button
          className="justify-self-start"
          disabled={!chosen || book.isPending}
          onClick={() => {
            if (chosen) send({ professional, startsAt: chosen })
          }}
        >
          {t('bookAppointment.book')}
        </Button>
      </CardContent>
    </Card>
  )
}

/** A professional writes a client into their own calendar, also outside of their hours. */
function ForClient() {
  const { t } = useTranslation()
  const offer = useOffer()
  const { book, send } = useBookAndGo()
  const [client, setClient] = useState<Pick<Member, 'personId' | 'name' | 'email'>>()
  const [when, setWhen] = useState('')
  const [checked, setChecked] = useState(false)
  if (offer.data === null) {
    return (
      <p className="text-sm">
        {t('bookAppointment.offerFirst')}{' '}
        <Link to="/appointments/offer" className="underline">
          {t('appointments.toOffer')}
        </Link>
      </p>
    )
  }
  const name = client && (client.name ?? client.email)
  return (
    <FormCard
      title={t('bookAppointment.forClient')}
      action={t('bookAppointment.book')}
      sending={book}
      onSubmit={() => {
        setChecked(true)
        if (!client || !name || !when) return
        const startsAt = new Date(when).toISOString()
        send({ client: client.personId, name: name.slice(0, 80), startsAt })
      }}
    >
      <PersonPicker label={t('bookAppointment.client')} onPick={setClient} />
      <p role="status" className="text-sm empty:hidden">
        {name && t('bookAppointment.chosen', { name })}
        {checked && !client && <span className="text-destructive">{t('form.required')}</span>}
      </p>
      <Field
        type="datetime-local"
        label={t('bookAppointment.when')}
        value={when}
        error={checked && !when ? t('form.required') : undefined}
        onChange={(event) => {
          setWhen(event.target.value)
        }}
      />
    </FormCard>
  )
}
