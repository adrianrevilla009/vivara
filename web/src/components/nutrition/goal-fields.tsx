import { useTranslation } from 'react-i18next'
import type { Goal } from '@/api/client'
import { GOAL_KEYS, parseAmount, type GoalKey } from '@/lib/amounts'
import { AmountField } from './field'

export type GoalTexts = Record<GoalKey, string>
export const NO_GOAL: GoalTexts = { energyKcal: '', proteinG: '', carbohydrateG: '', fatG: '' }

/** What nobody eats in a day. */
const MOST = { energyKcal: 20_000, proteinG: 5_000, carbohydrateG: 5_000, fatG: 5_000 }

/** Energy and macros as typed; a number out of bounds is an error, an empty text is absent. */
export function readGoal(texts: GoalTexts) {
  const goal: Partial<Goal> = {}
  const wrong = new Set<GoalKey>()
  for (const key of GOAL_KEYS) {
    if (!texts[key].trim()) continue
    const amount = parseAmount(texts[key])
    if (amount === undefined || amount > MOST[key]) wrong.add(key)
    else goal[key] = amount
  }
  return { goal, wrong }
}

/** `required` are the ones that may not stay empty. */
export function GoalFields({
  texts,
  required,
  checked,
  onChange,
}: {
  texts: GoalTexts
  required: readonly GoalKey[]
  checked: boolean
  onChange: (texts: GoalTexts) => void
}) {
  const { t } = useTranslation()
  const { goal, wrong } = readGoal(texts)
  const errorOf = (key: GoalKey) => {
    if (!checked) return undefined
    if (wrong.has(key)) return t('form.number')
    return required.includes(key) && goal[key] === undefined ? t('form.required') : undefined
  }
  return (
    <div className="grid grid-cols-2 gap-4 sm:grid-cols-4">
      {GOAL_KEYS.map((key) => (
        <AmountField
          key={key}
          label={`${t(`nutrient.${key}`)} (${key === 'energyKcal' ? 'kcal' : 'g'})`}
          value={texts[key]}
          error={errorOf(key)}
          onChange={(event) => {
            onChange({ ...texts, [key]: event.target.value })
          }}
        />
      ))}
    </div>
  )
}
