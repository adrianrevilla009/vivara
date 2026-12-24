import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { NewResult, Scoring } from '@/api/client'
import { AmountField, Field } from '@/components/nutrition/field'
import { parseAmount, typedAmount } from '@/lib/amounts'
import { formatTime, parseTime } from '@/lib/clock'
import { wholeNumber } from '@/lib/whole'
import { roundsOf, roundsValue } from './words'

type Score = Required<NewResult>

const MOST_REPS = 100_000
const MOST_IN_A_ROUND = 999

/** The fields for a result and what they say; `read` answers undefined while something is wrong. */
export function useScore(scoring: Scoring, before?: Score | null) {
  const [texts, setTexts] = useState(() => typed(scoring, before))
  const [finished, setFinished] = useState(before?.finished ?? true)
  const [scaled, setScaled] = useState(before?.scaled ?? false)
  const timed = scoring === 'TIME' && finished
  const read = (): Score | undefined => {
    const value = valueOf(finished ? scoring : 'REPS', texts)
    return value === undefined ? undefined : { value, finished, scaled }
  }
  return {
    read,
    fields: (checked: boolean) => (
      <ScoreFields
        {...{ scoring, texts, setTexts, finished, setFinished, scaled, setScaled, checked, timed }}
      />
    ),
  }
}

interface Texts {
  time: string
  rounds: string
  reps: string
  kg: string
}

function typed(scoring: Scoring, before: Score | null | undefined): Texts {
  const none = { time: '', rounds: '', reps: '', kg: '' }
  if (!before) return none
  const { value, finished } = before
  if (scoring === 'TIME' && finished) return { ...none, time: formatTime(value) }
  if (scoring === 'LOAD') return { ...none, kg: typedAmount(value / 1000) }
  if (scoring === 'ROUNDS') {
    const { rounds, reps } = roundsOf(value)
    return { ...none, rounds: String(rounds), reps: String(reps) }
  }
  return { ...none, reps: String(value) }
}

function valueOf(scoring: Scoring, texts: Texts): number | undefined {
  if (scoring === 'TIME') return parseTime(texts.time)
  if (scoring === 'REPS') return wholeNumber(texts.reps, 0, MOST_REPS)
  if (scoring === 'LOAD') {
    const kg = parseAmount(texts.kg)
    return kg !== undefined && kg <= 1000 ? Math.round(kg * 1000) : undefined
  }
  const rounds = wholeNumber(texts.rounds, 0, 1000)
  const reps = wholeNumber(texts.reps.trim() || '0', 0, MOST_IN_A_ROUND)
  return rounds === undefined || reps === undefined ? undefined : roundsValue(rounds, reps)
}

function ScoreFields({
  scoring,
  texts,
  setTexts,
  finished,
  setFinished,
  scaled,
  setScaled,
  checked,
  timed,
}: {
  scoring: Scoring
  texts: Texts
  setTexts: (texts: Texts) => void
  finished: boolean
  setFinished: (finished: boolean) => void
  scaled: boolean
  setScaled: (scaled: boolean) => void
  checked: boolean
  timed: boolean
}) {
  const { t } = useTranslation()
  const amount = (key: 'rounds' | 'reps' | 'kg', wrong: boolean) => (
    <AmountField
      label={t(`training.amounts.${key}`)}
      value={texts[key]}
      error={checked && wrong ? t('form.number') : undefined}
      onChange={(event) => {
        setTexts({ ...texts, [key]: event.target.value })
      }}
    />
  )
  const wrong = valueOf(finished ? scoring : 'REPS', texts) === undefined
  return (
    <>
      <div className="grid grid-cols-2 gap-4">
        {timed && (
          <Field
            label={t('training.amounts.time')}
            placeholder="8:45"
            value={texts.time}
            error={checked && wrong ? t('training.wrongTime') : undefined}
            onChange={(event) => {
              setTexts({ ...texts, time: event.target.value })
            }}
          />
        )}
        {scoring === 'ROUNDS' && amount('rounds', wholeNumber(texts.rounds, 0, 1000) === undefined)}
        {scoring === 'LOAD' && amount('kg', wrong)}
        {(scoring === 'ROUNDS' || scoring === 'REPS' || !finished) &&
          amount(
            'reps',
            scoring === 'ROUNDS'
              ? wholeNumber(texts.reps.trim() || '0', 0, MOST_IN_A_ROUND) === undefined
              : wrong,
          )}
      </div>
      {scoring === 'TIME' && (
        <Check
          label={t('training.ranOut')}
          checked={!finished}
          onChange={(ranOut) => {
            setFinished(!ranOut)
          }}
        />
      )}
      <Check label={t('training.wasScaled')} checked={scaled} onChange={setScaled} />
    </>
  )
}

export function Check({
  label,
  checked,
  onChange,
}: {
  label: string
  checked: boolean
  onChange: (checked: boolean) => void
}) {
  return (
    <label className="flex min-h-8 items-center gap-2 text-sm">
      <input
        type="checkbox"
        className="accent-primary size-4"
        checked={checked}
        onChange={(event) => {
          onChange(event.target.checked)
        }}
      />
      {label}
    </label>
  )
}
