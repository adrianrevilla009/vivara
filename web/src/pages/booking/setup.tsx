import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import {
  useAddClassType,
  useAddPlace,
  useAddRoom,
  useClassTypes,
  useCloseDay,
  useOpenDay,
  usePlaces,
  usePolicy,
  useSetPolicy,
} from '@/api/booking'
import type { Place, Policy } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountField, Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, today } from '@/lib/dates'
import { wholeNumber } from '@/lib/whole'
import { useActive } from '@/tenancy/active'

/** What classes are made of. It changes rarely, so it is not on the page of the plan. */
export function SetupPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('classes:manage')) {
    return <PageHeading title={t('setup.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('setup.title')} text={t('setup.text')} />
      <div className="grid max-w-3xl gap-6">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/planning">{t('setup.toPlanning')}</Link>
        </Button>
        <Places />
        <NewPlace />
        <Types />
        <NewType />
        <Rules />
      </div>
    </>
  )
}

function Places() {
  const { t } = useTranslation()
  const places = usePlaces()
  if (places.isPending) return <Loading />
  if (!places.data) return <LoadError error={places.error} retry={() => void places.refetch()} />
  return (
    <section aria-label={t('setup.places')} className="grid gap-3">
      <h2 className="font-semibold">{t('setup.places')}</h2>
      {places.data.length === 0 && (
        <p className="text-muted-foreground text-sm">{t('setup.noPlaces')}</p>
      )}
      {places.data.map((place) => (
        <PlaceCard key={place.id} place={place} />
      ))}
    </section>
  )
}

function PlaceCard({ place }: { place: Place }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const open = useOpenDay(place.id)
  return (
    <Card>
      <CardContent className="grid gap-5">
        <div>
          <h3 className="font-medium wrap-anywhere">{place.name}</h3>
          <p className="text-muted-foreground text-sm">{place.timeZone.replaceAll('_', ' ')}</p>
        </div>
        {place.rooms.length > 0 && (
          <ul aria-label={t('setup.rooms', { place: place.name })} className="grid gap-1 text-sm">
            {place.rooms.map(({ id, name, capacity }) => (
              <li key={id} className="wrap-anywhere">
                {name}
                <span className="text-muted-foreground">
                  {' · '}
                  {t('setup.seats', { count: capacity })}
                </span>
              </li>
            ))}
          </ul>
        )}
        <NewRoom place={place} />
        {place.closedDays.length > 0 && (
          <ul aria-label={t('setup.closed', { place: place.name })} className="grid gap-2">
            {place.closedDays.map((date) => {
              const day = formatDay(date, region, { dateStyle: 'full' })
              return (
                <li key={date} className="flex flex-wrap items-center gap-3 text-sm">
                  {t('setup.closedOn', { day })}
                  <Button
                    variant="outline"
                    aria-label={t('setup.openName', { place: place.name, day })}
                    disabled={open.isPending}
                    onClick={() => {
                      open.mutate(date)
                    }}
                  >
                    {t('setup.open')}
                  </Button>
                </li>
              )
            })}
          </ul>
        )}
        <Problem error={open.error} />
        <CloseDay place={place} />
      </CardContent>
    </Card>
  )
}

function NewRoom({ place }: { place: Place }) {
  const { t } = useTranslation()
  const add = useAddRoom(place.id)
  const [name, setName] = useState('')
  const [seats, setSeats] = useState('')
  const [checked, setChecked] = useState(false)
  const capacity = wholeNumber(seats, 1, 500)
  return (
    <form
      noValidate
      aria-label={t('setup.newRoom', { place: place.name })}
      className="grid gap-3 sm:grid-cols-[1fr_7rem_auto]"
      onSubmit={(event) => {
        event.preventDefault()
        setChecked(true)
        if (!name.trim() || capacity === undefined) return
        add.mutate(
          { name: name.trim(), capacity },
          {
            onSuccess: () => {
              setName('')
              setSeats('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <Field
        label={t('setup.room')}
        maxLength={80}
        value={name}
        error={checked && !name.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setName(event.target.value)
        }}
      />
      <AmountField
        label={t('setup.capacity')}
        value={seats}
        error={checked && capacity === undefined ? t('form.number') : undefined}
        onChange={(event) => {
          setSeats(event.target.value)
        }}
      />
      <Button type="submit" variant="outline" className="sm:mt-5.5" disabled={add.isPending}>
        {t('setup.addRoom')}
      </Button>
      <Problem error={add.error} />
    </form>
  )
}

function CloseDay({ place }: { place: Place }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const close = useCloseDay(place.id)
  const [date, setDate] = useState(today())
  const day = isDay(date) ? formatDay(date, region, { dateStyle: 'full' }) : ''
  return (
    <div className="flex flex-wrap items-end gap-3">
      <Field
        type="date"
        label={t('setup.closeDay')}
        value={date}
        min={today()}
        onChange={(event) => {
          setDate(event.target.value)
        }}
      />
      <ConfirmButton
        label={t('setup.closeName', { place: place.name })}
        question={t('setup.closeQuestion', { place: place.name, day })}
        disabled={!day || close.isPending}
        onConfirm={() => {
          close.mutate(date)
        }}
      >
        {t('setup.close')}
      </ConfirmButton>
      <Problem error={close.error} />
    </div>
  )
}

const zones = () => Intl.supportedValuesOf('timeZone')

function NewPlace() {
  const { t } = useTranslation()
  const add = useAddPlace()
  const [name, setName] = useState('')
  const [timeZone, setTimeZone] = useState(() => Intl.DateTimeFormat().resolvedOptions().timeZone)
  const [checked, setChecked] = useState(false)
  return (
    <FormCard
      title={t('setup.newPlace')}
      action={t('setup.add')}
      sending={add}
      onSubmit={() => {
        setChecked(true)
        if (!name.trim()) return
        add.mutate(
          { name: name.trim(), timeZone },
          {
            onSuccess: () => {
              setName('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <Field
          label={t('setup.name')}
          maxLength={80}
          value={name}
          error={checked && !name.trim() ? t('form.required') : undefined}
          onChange={(event) => {
            setName(event.target.value)
          }}
        />
        <Choice
          label={t('setup.timeZone')}
          value={timeZone}
          onChange={(event) => {
            setTimeZone(event.target.value)
          }}
        >
          {[...new Set([timeZone, ...zones()])].sort().map((zone) => (
            <option key={zone} value={zone}>
              {zone.replaceAll('_', ' ')}
            </option>
          ))}
        </Choice>
      </div>
    </FormCard>
  )
}

function Types() {
  const { t } = useTranslation()
  const types = useClassTypes()
  if (types.isPending) return <Loading />
  if (!types.data) return <LoadError error={types.error} retry={() => void types.refetch()} />
  return (
    <section aria-label={t('setup.types')} className="grid gap-3">
      <h2 className="font-semibold">{t('setup.types')}</h2>
      {types.data.length === 0 && (
        <p className="text-muted-foreground text-sm">{t('setup.noTypes')}</p>
      )}
      {types.data.length > 0 && (
        <Card>
          <ul className="divide-y">
            {types.data.map(({ id, name, minutes, capacity, waitlist, credits, ...rest }) => (
              <li key={id} className="px-5 py-3 text-sm">
                <span className="block text-base font-medium wrap-anywhere">{name}</span>
                {t('setup.typeFacts', { minutes, capacity, waitlist })}
                {credits > 0 && `, ${t('setup.typeCost', { count: credits })}`}
                <span className="text-muted-foreground block">
                  {t('setup.typeRules', {
                    opens: rest.opensHoursBefore,
                    cancel: rest.cancelHoursBefore,
                  })}
                </span>
              </li>
            ))}
          </ul>
        </Card>
      )}
    </section>
  )
}

/** The numbers of a type of class with the limits of the contract. */
const NUMBERS = {
  minutes: [5, 720],
  capacity: [1, 500],
  waitlist: [0, 100],
  opensHoursBefore: [1, 672],
  cancelHoursBefore: [0, 72],
  credits: [0, 20],
} as const
type Numbers = keyof typeof NUMBERS
const NEW_TYPE: Record<Numbers, string> = {
  minutes: '60',
  capacity: '15',
  waitlist: '5',
  opensHoursBefore: '168',
  cancelHoursBefore: '12',
  credits: '0',
}

function NewType() {
  const { t } = useTranslation()
  const add = useAddClassType()
  const [name, setName] = useState('')
  const [texts, setTexts] = useState(NEW_TYPE)
  const [checked, setChecked] = useState(false)
  const read = (key: Numbers) => wholeNumber(texts[key], NUMBERS[key][0], NUMBERS[key][1])
  return (
    <FormCard
      title={t('setup.newType')}
      action={t('setup.add')}
      sending={add}
      onSubmit={() => {
        setChecked(true)
        const minutes = read('minutes')
        const capacity = read('capacity')
        const waitlist = read('waitlist')
        const opensHoursBefore = read('opensHoursBefore')
        const cancelHoursBefore = read('cancelHoursBefore')
        if (!name.trim() || minutes === undefined || capacity === undefined) return
        if (waitlist === undefined || opensHoursBefore === undefined) return
        const credits = read('credits')
        if (cancelHoursBefore === undefined || credits === undefined) return
        const hours = { opensHoursBefore, cancelHoursBefore }
        const numbers = { minutes, capacity, waitlist, ...hours, credits }
        add.mutate(
          { name: name.trim(), ...numbers },
          {
            onSuccess: () => {
              setName('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <Field
        label={t('setup.typeName')}
        maxLength={80}
        value={name}
        error={checked && !name.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setName(event.target.value)
        }}
      />
      <div className="grid grid-cols-2 gap-4 sm:grid-cols-3">
        {(Object.keys(NUMBERS) as Numbers[]).map((key) => (
          <AmountField
            key={key}
            label={t(`setup.${key}`)}
            value={texts[key]}
            error={
              checked && read(key) === undefined
                ? t('setup.between', { least: NUMBERS[key][0], most: NUMBERS[key][1] })
                : undefined
            }
            onChange={(event) => {
              setTexts({ ...texts, [key]: event.target.value })
            }}
          />
        ))}
      </div>
    </FormCard>
  )
}

function Rules() {
  const policy = usePolicy()
  if (policy.isPending) return <Loading />
  if (!policy.data) return <LoadError error={policy.error} retry={() => void policy.refetch()} />
  return <RulesForm policy={policy.data} />
}

function RulesForm({ policy }: { policy: Policy }) {
  const { t } = useTranslation()
  const set = useSetPolicy()
  const [most, setMost] = useState(String(policy.mostUpcoming))
  const [strikes, setStrikes] = useState(String(policy.strikes))
  const mostUpcoming = wholeNumber(most, 1, 100)
  const allowed = wholeNumber(strikes, 0, 100)
  return (
    <FormCard
      title={t('setup.rules')}
      action={t('setup.save')}
      sending={set}
      onSubmit={() => {
        if (mostUpcoming === undefined || allowed === undefined) return
        set.mutate({ mostUpcoming, strikes: allowed })
      }}
    >
      <AmountField
        label={t('setup.mostUpcoming')}
        value={most}
        error={mostUpcoming === undefined ? t('setup.between', { least: 1, most: 100 }) : undefined}
        onChange={(event) => {
          setMost(event.target.value)
        }}
      />
      <AmountField
        label={t('setup.strikes')}
        value={strikes}
        error={allowed === undefined ? t('setup.between', { least: 0, most: 100 }) : undefined}
        onChange={(event) => {
          setStrikes(event.target.value)
        }}
      />
    </FormCard>
  )
}
