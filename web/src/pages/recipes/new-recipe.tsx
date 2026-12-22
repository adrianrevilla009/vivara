import { IconPlus, IconX } from '@tabler/icons-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import type { Food, FoodAmount } from '@/api/client'
import { useAddRecipe } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { PageHeading } from '@/components/layout/page-heading'
import { AmountForm, MOST_AMOUNT } from '@/components/nutrition/amount-form'
import { AmountField, Field, focusWrong } from '@/components/nutrition/field'
import { FoodPicker } from '@/components/nutrition/food-picker'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { parseAmount, useAmounts } from '@/lib/amounts'
import { useActive } from '@/tenancy/active'

interface Ingredient {
  key: string
  food: Food
  amount: FoodAmount
  total: number
}

const MOST_INGREDIENTS = 30

export function NewRecipePage() {
  const { t } = useTranslation()
  const { plain } = useAmounts()
  const { may } = useActive()
  const navigate = useNavigate()
  const add = useAddRecipe()
  const [name, setName] = useState('')
  const [portionsText, setPortionsText] = useState('4')
  const [ingredients, setIngredients] = useState<Ingredient[]>([])
  const [shared, setShared] = useState(false)
  const [checked, setChecked] = useState(false)
  const [adding, setAdding] = useState(false)
  const portions = parseAmount(portionsText)
  const portionsValid = !!portions && portions <= MOST_AMOUNT

  const save = () => {
    setChecked(true)
    if (!name.trim() || !portionsValid || ingredients.length === 0) return
    add.mutate(
      {
        name: name.trim(),
        portions,
        ingredients: ingredients.map(({ amount }) => amount),
        shared,
      },
      { onSuccess: (id) => void navigate(`/recipes/${id}`, { replace: true }) },
    )
  }

  return (
    <>
      <PageHeading title={t('recipes.new')} />
      <Card className="max-w-2xl">
        <CardContent className="grid gap-6">
          <div className="grid gap-4 sm:grid-cols-[1fr_8rem]">
            <Field
              label={t('form.name')}
              maxLength={200}
              value={name}
              error={checked && !name.trim() ? t('form.required') : undefined}
              onChange={(event) => {
                setName(event.target.value)
              }}
            />
            <AmountField
              label={t('recipes.portions')}
              value={portionsText}
              error={checked && !portionsValid ? t('form.number') : undefined}
              onChange={(event) => {
                setPortionsText(event.target.value)
              }}
            />
          </div>
          <section className="grid gap-3">
            <h2 className="font-semibold">{t('recipes.ingredients')}</h2>
            <ul className="divide-y empty:hidden">
              {ingredients.map(({ key, food, total }) => (
                <li key={key} className="flex items-center gap-3 py-2">
                  <span className="min-w-0 flex-1 wrap-anywhere">{food.name}</span>
                  <span className="text-muted-foreground text-sm tabular-nums">
                    {`${plain(total)} ${food.basis.toLowerCase()}`}
                  </span>
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label={t('diary.removeName', { name: food.name })}
                    onClick={() => {
                      setIngredients(ingredients.filter((other) => other.key !== key))
                    }}
                  >
                    <IconX aria-hidden />
                  </Button>
                </li>
              ))}
            </ul>
            {checked && ingredients.length === 0 && (
              <p role="alert" className="text-destructive text-sm">
                {t('recipes.noIngredients')}
              </p>
            )}
            {adding ? (
              <AddIngredient
                onAdd={(ingredient) => {
                  setIngredients([...ingredients, ingredient])
                  setAdding(false)
                }}
              />
            ) : (
              <Button
                variant="outline"
                className="justify-self-start"
                disabled={ingredients.length >= MOST_INGREDIENTS}
                onClick={() => {
                  setAdding(true)
                }}
              >
                <IconPlus aria-hidden />
                {t('recipes.addIngredient')}
              </Button>
            )}
          </section>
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
              {t('recipes.share')}
            </label>
          )}
          {add.error && (
            <p role="alert" className="text-destructive text-sm">
              {t(messageOf(add.error))}
            </p>
          )}
          <Button
            className="justify-self-start"
            disabled={add.isPending}
            onClick={(event) => {
              save()
              if (event.currentTarget.parentElement) focusWrong(event.currentTarget.parentElement)
            }}
          >
            {t(add.isPending ? 'form.saving' : 'recipes.save')}
          </Button>
        </CardContent>
      </Card>
    </>
  )
}

function AddIngredient({ onAdd }: { onAdd: (ingredient: Ingredient) => void }) {
  const { t } = useTranslation()
  const [food, setFood] = useState<Food>()
  return (
    <div className="rounded-lg border p-4">
      {food ? (
        <AmountForm
          food={food}
          action={t('recipes.addIngredient')}
          busy={false}
          onSubmit={(amount, total) => {
            onAdd({ key: crypto.randomUUID(), food, amount, total })
          }}
          onBack={() => {
            setFood(undefined)
          }}
        />
      ) : (
        <FoodPicker onPick={setFood} />
      )}
    </div>
  )
}
