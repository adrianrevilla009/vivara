import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Day, Measures } from '@/api/client'
import { useProposeTarget, useRemoveTarget, useSetTarget } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Facts } from '@/components/nutrition/facts'
import { AmountField, Choice, Field, focusWrong } from '@/components/nutrition/field'
import { GoalFields, NO_GOAL, readGoal, type GoalTexts } from '@/components/nutrition/goal-fields'
import { HealthConsent, useMyDay } from '@/components/nutrition/health-consent'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { GOAL_KEYS, parseAmount, typedAmount, useAmounts } from '@/lib/amounts'
import { formatDay, isDay, today } from '@/lib/dates'

export function TargetsPage() {
  const { t } = useTranslation()
  const { day, canLog } = useMyDay(today())
  const [texts, setTexts] = useState<GoalTexts>(NO_GOAL)
  return (
    <>
      <PageHeading title={t('targets.title')} text={t('targets.text')} />
      {day.isPending && <Loading />}
      {day.isError && !day.data && <LoadError error={day.error} retry={() => void day.refetch()} />}
      {day.data && (
        <div className="grid max-w-2xl gap-4">
          {!canLog && <HealthConsent />}
          {day.data.target && <CurrentTarget target={day.data.target} />}
          {canLog && (
            <>
              <SetTarget texts={texts} onChange={setTexts} />
              <Proposal onProposed={setTexts} />
            </>
          )}
        </div>
      )}
    </>
  )
}

function CurrentTarget({ target }: { target: NonNullable<Day['target']> }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const remove = useRemoveTarget()
  const since = t('targets.current', {
    date: formatDay(target.from, region, { dateStyle: 'long' }),
  })
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-4">
        <h2 className="font-semibold">{since}</h2>
        <Facts label={since} of={target.goal} />
        <ConfirmButton
          label={t('targets.remove')}
          question={t('targets.removeQuestion')}
          disabled={remove.isPending}
          onConfirm={() => {
            remove.mutate(target.from)
          }}
        >
          {t('form.remove')}
        </ConfirmButton>
        {remove.error && (
          <p role="alert" className="text-destructive text-sm">
            {t(messageOf(remove.error))}
          </p>
        )}
      </CardContent>
    </Card>
  )
}

function SetTarget({
  texts,
  onChange,
}: {
  texts: GoalTexts
  onChange: (texts: GoalTexts) => void
}) {
  const { t } = useTranslation()
  const set = useSetTarget()
  const [from, setFrom] = useState(today())
  const [checked, setChecked] = useState(false)
  return (
    <Card>
      <CardContent>
        <form
          noValidate
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            setChecked(true)
            focusWrong(event.currentTarget)
            const { goal, wrong } = readGoal(texts)
            const { energyKcal, proteinG, carbohydrateG, fatG } = goal
            if (wrong.size > 0 || !isDay(from)) return
            if (energyKcal === undefined || proteinG === undefined) return
            if (carbohydrateG === undefined || fatG === undefined) return
            set.mutate({ from, goal: { energyKcal, proteinG, carbohydrateG, fatG } })
          }}
        >
          <Field
            type="date"
            label={t('targets.from')}
            className="max-w-48"
            value={from}
            error={isDay(from) ? undefined : t('form.required')}
            onChange={(event) => {
              setFrom(event.target.value)
            }}
          />
          <GoalFields texts={texts} required={GOAL_KEYS} checked={checked} onChange={onChange} />
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" disabled={set.isPending}>
              {t(set.isPending ? 'form.saving' : 'targets.save')}
            </Button>
            <p aria-live="polite" className="text-sm">
              {set.isSuccess && t('form.saved')}
              {set.error && <span className="text-destructive">{t(messageOf(set.error))}</span>}
            </p>
          </div>
        </form>
      </CardContent>
    </Card>
  )
}

const ACTIVITIES = ['SEDENTARY', 'LIGHT', 'MODERATE', 'HIGH', 'VERY_HIGH'] as const
const AIMS = ['LOSE', 'KEEP', 'GAIN'] as const
const SEXES = ['FEMALE', 'MALE'] as const

const within = (value: number | undefined, least: number, most: number) =>
  value !== undefined && value >= least && value <= most

function Proposal({ onProposed }: { onProposed: (texts: GoalTexts) => void }) {
  const { t } = useTranslation()
  const propose = useProposeTarget()
  const [checked, setChecked] = useState(false)
  const [sex, setSex] = useState<Measures['sex']>('FEMALE')
  const [activity, setActivity] = useState<Measures['activity']>('LIGHT')
  const [aim, setAim] = useState<Measures['aim']>('KEEP')
  const [texts, setTexts] = useState({ age: '', height: '', weight: '' })
  const age = parseAmount(texts.age)
  const height = parseAmount(texts.height)
  const weight = parseAmount(texts.weight)
  // The limits of the contract: the equation holds for adults.
  const right = {
    age: within(age, 18, 110) && Number.isInteger(age),
    height: within(height, 100, 250),
    weight: within(weight, 30, 400),
  }
  const measure = (key: keyof typeof texts) => ({
    label: t(`targets.${key}`),
    value: texts[key],
    error: checked && !right[key] ? t('form.number') : undefined,
    onChange: (event: { target: { value: string } }) => {
      setTexts({ ...texts, [key]: event.target.value })
    },
  })
  return (
    <Card>
      <CardContent>
        <form
          noValidate
          className="grid gap-4"
          onSubmit={(event) => {
            event.preventDefault()
            setChecked(true)
            focusWrong(event.currentTarget)
            if (!age || !height || !weight) return
            if (!right.age || !right.height || !right.weight) return
            propose.mutate(
              { sex, age, heightCm: height, weightKg: weight, activity, aim },
              {
                onSuccess: (goal) => {
                  onProposed({
                    energyKcal: typedAmount(goal.energyKcal),
                    proteinG: typedAmount(goal.proteinG),
                    carbohydrateG: typedAmount(goal.carbohydrateG),
                    fatG: typedAmount(goal.fatG),
                  })
                },
              },
            )
          }}
        >
          <div className="grid gap-1">
            <h2 className="font-semibold">{t('targets.propose')}</h2>
            <p className="text-muted-foreground text-sm">{t('targets.proposeText')}</p>
          </div>
          <div className="grid grid-cols-2 gap-4 sm:grid-cols-4">
            <Options
              label={t('targets.sex')}
              value={sex}
              options={SEXES}
              textOf={(option) => t(`targets.sexes.${option}`)}
              onChange={setSex}
            />
            <AmountField {...measure('age')} />
            <AmountField {...measure('height')} />
            <AmountField {...measure('weight')} />
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <Options
              label={t('targets.activity')}
              value={activity}
              options={ACTIVITIES}
              textOf={(option) => t(`targets.activities.${option}`)}
              onChange={setActivity}
            />
            <Options
              label={t('targets.aim')}
              value={aim}
              options={AIMS}
              textOf={(option) => t(`targets.aims.${option}`)}
              onChange={setAim}
            />
          </div>
          <Button
            type="submit"
            variant="outline"
            className="justify-self-start"
            disabled={propose.isPending}
          >
            {t('targets.calculate')}
          </Button>
          <p aria-live="polite" className="text-sm empty:hidden">
            {propose.isSuccess && t('targets.proposed')}
            {propose.error && (
              <span className="text-destructive">{t(messageOf(propose.error))}</span>
            )}
          </p>
        </form>
      </CardContent>
    </Card>
  )
}

function Options<Value extends string>({
  label,
  value,
  options,
  textOf,
  onChange,
}: {
  label: string
  value: Value
  options: readonly Value[]
  textOf: (option: Value) => string
  onChange: (value: Value) => void
}) {
  return (
    <Choice
      label={label}
      value={value}
      onChange={(event) => {
        const chosen = options.find((option) => option === event.target.value)
        if (chosen) onChange(chosen)
      }}
    >
      {options.map((option) => (
        <option key={option} value={option}>
          {textOf(option)}
        </option>
      ))}
    </Choice>
  )
}
