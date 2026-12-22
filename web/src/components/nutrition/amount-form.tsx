import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Food, FoodAmount } from '@/api/client'
import { Button } from '@/components/ui/button'
import { parseAmount } from '@/lib/amounts'
import { Facts } from './facts'
import { AmountField, Choice, focusWrong } from './field'

/** What the services accept. */
export const MOST_AMOUNT = 10_000

/** A position in the list of servings, or the basis of the food. */
const BASIS = 'basis'

/** Asks how much of a food, in its basis or in one of its servings. */
export function AmountForm({
  food,
  action,
  busy,
  onSubmit,
  onBack,
}: {
  food: Food
  action: string
  busy: boolean
  onSubmit: (amount: FoodAmount, grams: number) => void
  onBack: () => void
}) {
  const { t } = useTranslation()
  const heading = useRef<HTMLHeadingElement>(null)
  const [unit, setUnit] = useState(food.servings.length > 0 ? '0' : BASIS)
  const [text, setText] = useState(food.servings.length > 0 ? '1' : '100')
  const [checked, setChecked] = useState(false)
  useEffect(() => {
    heading.current?.focus()
  }, [])

  const serving = unit === BASIS ? undefined : food.servings[Number(unit)]
  const count = parseAmount(text)
  const total = count === undefined ? 0 : count * (serving?.amount ?? 1)
  const valid = count !== undefined && total >= 0.001 && total <= MOST_AMOUNT
  const basis = food.basis.toLowerCase()
  const eaten = Object.fromEntries(
    Object.entries(food.nutrition).map(([key, amount]) => [key, (amount * total) / 100]),
  )

  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        event.stopPropagation()
        setChecked(true)
        focusWrong(event.currentTarget)
        if (!valid) return
        const amount = serving ? { servings: { label: serving.label, count } } : { amount: count }
        onSubmit({ id: food.id, ...amount }, total)
      }}
    >
      <div>
        <h2 ref={heading} tabIndex={-1} className="font-semibold wrap-anywhere outline-none">
          {food.name}
        </h2>
        <p className="text-muted-foreground text-sm">
          {[food.brand, t(`foods.source.${food.origin.source}`)].filter(Boolean).join(' · ')}
        </p>
      </div>
      <div className="grid grid-cols-2 gap-4">
        <AmountField
          label={t('diary.amount')}
          value={text}
          error={checked && !valid ? t('form.number') : undefined}
          onChange={(event) => {
            setText(event.target.value)
          }}
        />
        <Choice
          label={t('foods.amountIn')}
          value={unit}
          onChange={(event) => {
            setUnit(event.target.value)
          }}
        >
          <option value={BASIS}>{basis}</option>
          {food.servings.map(({ label, amount }, position) => (
            <option key={label} value={position}>
              {`${label} (${amount} ${basis})`}
            </option>
          ))}
        </Choice>
      </div>
      <Facts label={t('foods.preview')} of={valid ? eaten : { energyKcal: 0 }} />
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={busy}>
          {action}
        </Button>
        <Button variant="outline" onClick={onBack}>
          {t('foods.other')}
        </Button>
      </div>
    </form>
  )
}
