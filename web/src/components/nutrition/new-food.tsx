import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { AddFood, Food } from '@/api/client'
import { isBarcode, useAddFood } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { Button } from '@/components/ui/button'
import { GOAL_KEYS, parseAmount, type GoalKey } from '@/lib/amounts'
import { useActive } from '@/tenancy/active'
import { AmountField, Choice, Field, focusWrong } from './field'

/** More than this fits in no 100 g; the service has the last word. */
const MOST = { energyKcal: 950, proteinG: 100, carbohydrateG: 100, fatG: 100 }

type Texts = Record<
  GoalKey | 'name' | 'brand' | 'barcode' | 'servingLabel' | 'servingAmount',
  string
>

export function NewFood({
  name = '',
  barcode = '',
  onAdded,
  onBack,
}: {
  name?: string
  barcode?: string
  onAdded: (food: Food) => void
  onBack: () => void
}) {
  const { t } = useTranslation()
  const { may } = useActive()
  const add = useAddFood()
  const [basis, setBasis] = useState<'G' | 'ML'>('G')
  const [shared, setShared] = useState(false)
  const [checked, setChecked] = useState(false)
  const [texts, setTexts] = useState<Texts>({
    name,
    barcode,
    brand: '',
    energyKcal: '',
    proteinG: '',
    carbohydrateG: '',
    fatG: '',
    servingLabel: '',
    servingAmount: '',
  })
  const unit = basis.toLowerCase()
  const bind = (key: keyof Texts) => ({
    value: texts[key],
    onChange: (event: { target: { value: string } }) => {
      setTexts({ ...texts, [key]: event.target.value })
    },
  })

  const errors: Partial<Record<keyof Texts, string>> = {}
  if (!texts.name.trim()) errors.name = t('form.required')
  if (texts.barcode.trim() && !isBarcode(texts.barcode.trim())) errors.barcode = t('form.number')
  for (const key of GOAL_KEYS) {
    const amount = parseAmount(texts[key])
    const missing = key !== 'energyKcal' && !texts[key].trim()
    if (!missing && (amount === undefined || amount > MOST[key])) errors[key] = t('form.number')
  }
  const serving = parseAmount(texts.servingAmount)
  if (texts.servingLabel.trim() && !serving) errors.servingAmount = t('form.number')
  if (texts.servingAmount.trim() && !texts.servingLabel.trim())
    errors.servingLabel = t('form.required')
  const show = (key: keyof Texts) => (checked ? errors[key] : undefined)

  const submit = () => {
    setChecked(true)
    if (Object.keys(errors).length > 0) return
    const nutrition: AddFood['nutrition'] = { energyKcal: parseAmount(texts.energyKcal) ?? 0 }
    for (const key of GOAL_KEYS) {
      const amount = parseAmount(texts[key])
      if (amount !== undefined) nutrition[key] = amount
    }
    const food: AddFood = {
      name: texts.name.trim(),
      ...(texts.brand.trim() && { brand: texts.brand.trim() }),
      ...(texts.barcode.trim() && { barcode: texts.barcode.trim() }),
      basis,
      nutrition,
      servings: serving ? [{ label: texts.servingLabel.trim(), amount: serving }] : [],
      shared,
    }
    add.mutate(food, { onSuccess: onAdded })
  }

  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        // The form may stand inside a page with another one.
        event.stopPropagation()
        focusWrong(event.currentTarget)
        submit()
      }}
    >
      <h2 className="font-semibold">{t('foods.new')}</h2>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t('form.name')} maxLength={200} error={show('name')} {...bind('name')} />
        <Field label={t('foods.brand')} maxLength={200} {...bind('brand')} />
        <Field
          label={t('foods.barcode')}
          inputMode="numeric"
          maxLength={14}
          error={show('barcode')}
          {...bind('barcode')}
        />
        <Choice
          label={t('foods.basis')}
          value={basis}
          onChange={(event) => {
            setBasis(event.target.value === 'ML' ? 'ML' : 'G')
          }}
        >
          <option value="G">{t('foods.G')}</option>
          <option value="ML">{t('foods.ML')}</option>
        </Choice>
      </div>
      <fieldset className="grid grid-cols-2 gap-4 sm:grid-cols-4">
        <legend className="mb-3 text-sm font-semibold">{t('foods.facts', { unit })}</legend>
        {GOAL_KEYS.map((key) => (
          <AmountField
            key={key}
            label={`${t(`nutrient.${key}`)} (${key === 'energyKcal' ? 'kcal' : 'g'})`}
            error={show(key)}
            {...bind(key)}
          />
        ))}
      </fieldset>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field
          label={t('foods.servingLabel')}
          maxLength={200}
          error={show('servingLabel')}
          {...bind('servingLabel')}
        />
        <AmountField
          label={t('foods.servingAmount', { unit })}
          error={show('servingAmount')}
          {...bind('servingAmount')}
        />
      </div>
      {may('foods:manage') && (
        <label className="flex items-center gap-3 text-sm">
          <input
            type="checkbox"
            className="accent-primary size-5"
            checked={shared}
            onChange={(event) => {
              setShared(event.target.checked)
            }}
          />
          {t('foods.shared')}
        </label>
      )}
      {add.error && (
        <p role="alert" className="text-destructive text-sm">
          {t(messageOf(add.error))}
        </p>
      )}
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={add.isPending}>
          {t(add.isPending ? 'form.saving' : 'form.save')}
        </Button>
        <Button variant="outline" onClick={onBack}>
          {t('foods.back')}
        </Button>
      </div>
    </form>
  )
}
