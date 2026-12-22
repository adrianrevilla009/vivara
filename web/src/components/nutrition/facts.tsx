import { useTranslation } from 'react-i18next'
import { GOAL_KEYS, useAmounts } from '@/lib/amounts'

/** Energy and macros in one row; what is not known is not shown. */
export function Facts({ of, label }: { of: Record<string, number | undefined>; label: string }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  return (
    <dl aria-label={label} className="flex flex-wrap gap-x-5 gap-y-2 text-sm">
      {GOAL_KEYS.map((key) => {
        const value = of[key]
        return (
          value !== undefined && (
            <div key={key}>
              <dt className="text-muted-foreground">{t(`nutrient.${key}`)}</dt>
              <dd className="font-semibold tabular-nums">{nutrient(key, value)}</dd>
            </div>
          )
        )
      })}
    </dl>
  )
}
