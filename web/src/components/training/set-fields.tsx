import { useTranslation } from 'react-i18next'
import type { Exercise, WorkSet } from '@/api/client'
import { AmountField, Choice } from '@/components/nutrition/field'
import { parseAmount, typedAmount } from '@/lib/amounts'
import { formatTime, parseTime } from '@/lib/clock'
import { wholeNumber } from '@/lib/whole'
import { useTrainingWords } from './words'

export const MUSCLES = [
  'CHEST',
  'BACK',
  'SHOULDERS',
  'ARMS',
  'CORE',
  'GLUTES',
  'LEGS',
  'FULL_BODY',
  'HEART',
] as const satisfies readonly Exercise['muscles'][number][]

/** What somebody types for a set, before it is read. */
export interface SetTexts {
  exerciseId: string
  reps: string
  kg: string
  time: string
  metres: string
  rpe: string
}
type Amount = Exclude<keyof SetTexts, 'exerciseId'>

/** The first is what counts and has to be there. */
const FIELDS: Record<Exercise['measure'], readonly Amount[]> = {
  WEIGHT: ['reps', 'kg'],
  REPS: ['reps', 'kg'],
  TIME: ['time', 'kg'],
  DISTANCE: ['metres', 'time', 'kg'],
}

export const typedSet = (set: WorkSet): SetTexts => ({
  exerciseId: set.exerciseId,
  reps: set.reps ? String(set.reps) : '',
  kg: typeof set.grams === 'number' ? typedAmount(set.grams / 1000) : '',
  time: set.seconds ? formatTime(set.seconds) : '',
  metres: set.metres ? String(set.metres) : '',
  rpe: set.rpe ? String(set.rpe) : '',
})

export const noSet = (exerciseId: string): SetTexts => typedSet({ exerciseId })

const read: Record<Amount, (text: string) => number | undefined> = {
  reps: (text) => wholeNumber(text, 1, 10_000),
  kg: (text) => {
    const kg = parseAmount(text)
    return kg === undefined || kg > 1000 ? undefined : Math.round(kg * 1000)
  },
  time: parseTime,
  metres: (text) => wholeNumber(text, 1, 1_000_000),
  rpe: (text) => wholeNumber(text, 1, 10),
}

/**
 * Which amounts have to be there and which are wrong. A plan may leave amounts open; what was done
 * says what counts.
 */
function check(texts: SetTexts, measure: Exercise['measure'], plan: boolean) {
  const needed = measure === 'WEIGHT' ? FIELDS.WEIGHT : FIELDS[measure].slice(0, 1)
  const shown: Amount[] = [...FIELDS[measure], 'rpe']
  const wrong = shown.filter((amount) => {
    const text = texts[amount].trim()
    return text ? read[amount](text) === undefined : !plan && needed.includes(amount)
  })
  return { shown, wrong }
}

/** The set, or undefined when something is missing or wrong. */
export function readSet(
  texts: SetTexts,
  measure: Exercise['measure'],
  plan = false,
): WorkSet | undefined {
  const { shown, wrong } = check(texts, measure, plan)
  if (wrong.length > 0) return undefined
  const amount = (key: Amount) => (shown.includes(key) ? (read[key](texts[key]) ?? null) : null)
  return {
    exerciseId: texts.exerciseId,
    reps: amount('reps'),
    grams: amount('kg'),
    seconds: amount('time'),
    metres: amount('metres'),
    rpe: amount('rpe'),
  }
}

export function ExerciseChoice({
  label,
  value,
  exercises,
  onChange,
}: {
  label: string
  value: string
  exercises: Exercise[]
  onChange: (id: string) => void
}) {
  const { t, i18n } = useTranslation()
  const { nameOf } = useTrainingWords()
  const offered = exercises
    .filter(({ retired, id }) => !retired || id === value)
    .map((exercise) => ({ ...exercise, shown: nameOf(exercise) }))
    .sort((a, b) => a.shown.localeCompare(b.shown, i18n.language))
  return (
    <Choice
      label={label}
      value={value}
      onChange={(event) => {
        onChange(event.target.value)
      }}
    >
      {MUSCLES.map((muscle) => {
        const those = offered.filter(({ muscles }) => muscles[0] === muscle)
        return (
          those.length > 0 && (
            <optgroup key={muscle} label={t(`exercises.muscles.${muscle}`)}>
              {those.map(({ id, shown }) => (
                <option key={id} value={id}>
                  {shown}
                </option>
              ))}
            </optgroup>
          )
        )
      })}
    </Choice>
  )
}

/** The amounts that make sense for an exercise. */
export function AmountFields({
  texts,
  measure,
  checked,
  plan = false,
  onChange,
}: {
  texts: SetTexts
  measure: Exercise['measure']
  checked: boolean
  plan?: boolean
  onChange: (texts: SetTexts) => void
}) {
  const { t } = useTranslation()
  const { shown, wrong } = check(texts, measure, plan)
  return shown.map((amount) => (
    <AmountField
      key={amount}
      label={t(`training.amounts.${amount}`)}
      value={texts[amount]}
      {...(amount === 'time' && { inputMode: 'text' as const, placeholder: '1:30' })}
      error={
        checked && wrong.includes(amount)
          ? t(amount === 'time' ? 'training.wrongTime' : 'form.number')
          : undefined
      }
      onChange={(event) => {
        onChange({ ...texts, [amount]: event.target.value })
      }}
    />
  ))
}
