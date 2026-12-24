import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useChangeOffer, useOffer, useWithdrawOffer } from '@/api/appointments'
import type { Offer } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountField, Choice, Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { wholeNumber } from '@/lib/whole'
import { useActive } from '@/tenancy/active'

const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'] as const
const MOST_HOURS = 28
const MOST_QUESTIONS = 10

/** When a professional works and what they want to know before a session. */
export function OfferPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('appointments:manage')) {
    return <PageHeading title={t('myOffer.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('myOffer.title')} text={t('myOffer.text')} />
      <div className="grid max-w-3xl gap-6">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/appointments">{t('myOffer.toAppointments')}</Link>
        </Button>
        <MyOffer />
      </div>
    </>
  )
}

function MyOffer() {
  const { t } = useTranslation()
  const offer = useOffer()
  const withdraw = useWithdrawOffer()
  // Here and not in the form: the first time, the form is a new one as soon as the offer is known.
  const change = useChangeOffer()
  if (offer.isPending) return <Loading />
  if (offer.data === undefined) {
    return <LoadError error={offer.error} retry={() => void offer.refetch()} />
  }
  return (
    <>
      <OfferForm key={offer.data ? 'known' : 'new'} offer={offer.data ?? empty()} change={change} />
      {offer.data && (
        <div className="grid justify-items-start gap-2">
          <ConfirmButton
            label={t('myOffer.withdraw')}
            question={t('myOffer.withdrawQuestion')}
            disabled={withdraw.isPending}
            onConfirm={() => {
              change.reset()
              withdraw.mutate()
            }}
          >
            {t('myOffer.withdraw')}
          </ConfirmButton>
          <Problem error={withdraw.error} />
        </div>
      )}
    </>
  )
}

const empty = (): Offer => ({
  title: '',
  minutes: 45,
  pause: 0,
  timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  hours: [{ day: 'MONDAY', from: '09:00', to: '13:00' }],
  questions: [],
})

function OfferForm({ offer, change }: { offer: Offer; change: ReturnType<typeof useChangeOffer> }) {
  const { t } = useTranslation()
  const [title, setTitle] = useState(offer.title)
  const [length, setLength] = useState(String(offer.minutes))
  const [rest, setRest] = useState(String(offer.pause))
  const [timeZone, setTimeZone] = useState(offer.timeZone)
  const [hours, setHours] = useState(offer.hours)
  const [questions, setQuestions] = useState(offer.questions)
  const [checked, setChecked] = useState(false)
  const minutes = wholeNumber(length, 10, 180)
  const pause = wholeNumber(rest, 0, 60)
  const isWrong = ({ from, to }: Offer['hours'][number]) => !from || !to || from >= to
  const setHour = (index: number, part: Partial<Offer['hours'][number]>) => {
    setHours(hours.map((one, i) => (i === index ? { ...one, ...part } : one)))
  }
  return (
    <FormCard
      title={t('myOffer.mine')}
      action={t('myOffer.save')}
      sending={change}
      onSubmit={() => {
        setChecked(true)
        if (!title.trim() || minutes === undefined || pause === undefined) return
        if (hours.some(isWrong)) return
        const asked = questions.map((one) => one.trim()).filter(Boolean)
        change.mutate({ title: title.trim(), minutes, pause, timeZone, hours, questions: asked })
      }}
    >
      <Field
        label={t('myOffer.name')}
        placeholder={t('myOffer.namePlaceholder')}
        maxLength={80}
        value={title}
        error={checked && !title.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setTitle(event.target.value)
        }}
      />
      <div className="grid gap-4 sm:grid-cols-3">
        <AmountField
          label={t('myOffer.minutes')}
          value={length}
          error={minutes === undefined ? t('setup.between', { least: 10, most: 180 }) : undefined}
          onChange={(event) => {
            setLength(event.target.value)
          }}
        />
        <AmountField
          label={t('myOffer.pause')}
          value={rest}
          error={pause === undefined ? t('setup.between', { least: 0, most: 60 }) : undefined}
          onChange={(event) => {
            setRest(event.target.value)
          }}
        />
        <Choice
          label={t('setup.timeZone')}
          value={timeZone}
          onChange={(event) => {
            setTimeZone(event.target.value)
          }}
        >
          {[...new Set([timeZone, ...Intl.supportedValuesOf('timeZone')])].sort().map((zone) => (
            <option key={zone} value={zone}>
              {zone.replaceAll('_', ' ')}
            </option>
          ))}
        </Choice>
      </div>
      <fieldset className="grid gap-3">
        <legend className="mb-2 text-sm font-medium">{t('myOffer.hours')}</legend>
        {hours.map((one, index) => (
          // Rows have no identity of their own; every field shows what the state says.
          <div key={index} className="grid gap-3 sm:grid-cols-[1fr_8rem_8rem_auto]">
            <Choice
              label={t('myOffer.day')}
              value={one.day}
              onChange={(event) => {
                setHour(index, { day: event.target.value as (typeof DAYS)[number] })
              }}
            >
              {DAYS.map((day) => (
                <option key={day} value={day}>
                  {t(`myOffer.days.${day}`)}
                </option>
              ))}
            </Choice>
            <Field
              type="time"
              label={t('myOffer.from')}
              value={one.from}
              error={checked && isWrong(one) ? t('myOffer.wrongHours') : undefined}
              onChange={(event) => {
                setHour(index, { from: event.target.value })
              }}
            />
            <Field
              type="time"
              label={t('myOffer.to')}
              value={one.to}
              onChange={(event) => {
                setHour(index, { to: event.target.value })
              }}
            />
            <Button
              variant="outline"
              className="justify-self-start sm:mt-5.5"
              aria-label={t('myOffer.removeHours', { number: index + 1 })}
              onClick={() => {
                setHours(hours.filter((_, i) => i !== index))
              }}
            >
              {t('myOffer.remove')}
            </Button>
          </div>
        ))}
        <Button
          variant="outline"
          className="justify-self-start"
          disabled={hours.length >= MOST_HOURS}
          onClick={() => {
            const last = hours.at(-1)
            const day = DAYS[last ? Math.min(DAYS.indexOf(last.day) + 1, 6) : 0] ?? 'MONDAY'
            setHours([...hours, { day, from: last?.from ?? '09:00', to: last?.to ?? '13:00' }])
          }}
        >
          {t('myOffer.addHours')}
        </Button>
      </fieldset>
      <fieldset className="grid gap-3">
        <legend className="mb-2 text-sm font-medium">{t('myOffer.questions')}</legend>
        {questions.map((question, index) => (
          <div key={index} className="grid gap-3 sm:grid-cols-[1fr_auto]">
            <Field
              label={t('myOffer.question', { number: index + 1 })}
              maxLength={200}
              value={question}
              onChange={(event) => {
                setQuestions(questions.map((one, i) => (i === index ? event.target.value : one)))
              }}
            />
            <Button
              variant="outline"
              className="justify-self-start sm:mt-5.5"
              aria-label={t('myOffer.removeQuestion', { number: index + 1 })}
              onClick={() => {
                setQuestions(questions.filter((_, i) => i !== index))
              }}
            >
              {t('myOffer.remove')}
            </Button>
          </div>
        ))}
        <Button
          variant="outline"
          className="justify-self-start"
          disabled={questions.length >= MOST_QUESTIONS}
          onClick={() => {
            setQuestions([...questions, ''])
          }}
        >
          {t('myOffer.addQuestion')}
        </Button>
      </fieldset>
    </FormCard>
  )
}
