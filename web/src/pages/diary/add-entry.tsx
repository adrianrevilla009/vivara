import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import type { Entry, Food, LogFood, RecipeSummary } from '@/api/client'
import { useLogFood, useRecipes } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountForm, MOST_AMOUNT } from '@/components/nutrition/amount-form'
import { Facts } from '@/components/nutrition/facts'
import { AmountField, Choice, Field, focusWrong } from '@/components/nutrition/field'
import { FoodPicker } from '@/components/nutrition/food-picker'
import { GoalFields, NO_GOAL, readGoal } from '@/components/nutrition/goal-fields'
import { HealthConsent, useMyDay } from '@/components/nutrition/health-consent'
import { Scan } from '@/components/nutrition/scan'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { parseAmount, typedAmount, useAmounts } from '@/lib/amounts'
import { formatDay, isDay, today } from '@/lib/dates'
import { changed, lately } from '@/offline/changes'
import { useKept, useNoConnection } from '@/offline/device'
import { isMeal, MEALS } from './meals'

type What = Omit<LogFood, 'meal'>
type Log = (what: What) => void
const WAYS = ['food', 'scan', 'recipe', 'quick'] as const
/** What works without a connection. */
const OFFLINE = ['lately', 'quick'] as const

export function AddEntryPage() {
  const params = useParams()
  const [search, setSearch] = useSearchParams()
  const { t } = useTranslation()
  const { region } = useAmounts()
  const navigate = useNavigate()
  const date = isDay(params.date) ? params.date : today()
  const asked = search.get('meal')
  const meal = isMeal(asked) ? asked : 'BREAKFAST'
  const ways = useNoConnection() ? OFFLINE : WAYS
  const [chosen, setWay] = useState<(typeof WAYS | typeof OFFLINE)[number]>('food')
  const way = ways.find((option) => option === chosen) ?? ways[0]
  const [isLogging, setIsLogging] = useState(false)
  const { day, canLog } = useMyDay(date)
  const log = useLogFood(date)
  const add: Log = (what) => {
    log.mutate({ meal, ...what }, { onSuccess: () => void navigate(`/diary/${date}`) })
  }

  return (
    <>
      <PageHeading title={t('add.title')} text={formatDay(date, region)} />
      {day.isPending && <Loading />}
      {day.isError && !day.data && <LoadError error={day.error} retry={() => void day.refetch()} />}
      {day.data && !canLog && <HealthConsent />}
      {canLog && (
        <Card className="max-w-2xl">
          <CardContent className="grid gap-6">
            <Choice
              label={t('diary.meal')}
              className="sm:max-w-60"
              value={meal}
              disabled={isLogging}
              onChange={(event) => {
                setSearch({ meal: event.target.value }, { replace: true })
              }}
            >
              {MEALS.map((option) => (
                <option key={option} value={option}>
                  {t(`meal.${option}`)}
                </option>
              ))}
            </Choice>
            <div role="group" aria-label={t('add.how')} className="flex flex-wrap gap-2">
              {ways.map((option) => (
                <Button
                  key={option}
                  variant={way === option ? 'default' : 'outline'}
                  aria-pressed={way === option}
                  onClick={() => {
                    setWay(option)
                    setIsLogging(false)
                  }}
                >
                  {t(`add.${option}`)}
                </Button>
              ))}
            </div>
            {way === 'lately' && <AddKnown busy={log.isPending} onLog={add} />}
            {way === 'food' && <AddFood busy={log.isPending} onLog={add} />}
            {way === 'scan' && (
              <Scan
                date={date}
                meal={meal}
                onLogging={() => {
                  setIsLogging(true)
                }}
                onDone={() => void navigate(`/diary/${date}`)}
              />
            )}
            {way === 'recipe' && <AddRecipe busy={log.isPending} onLog={add} />}
            {way === 'quick' && <AddQuick busy={log.isPending} onLog={add} />}
            {log.error && (
              <p role="alert" className="text-destructive text-sm">
                {t(messageOf(log.error))}
              </p>
            )}
          </CardContent>
        </Card>
      )}
    </>
  )
}

function AddFood({ busy, onLog }: { busy: boolean; onLog: Log }) {
  const { t } = useTranslation()
  const [food, setFood] = useState<Food>()
  if (!food) return <FoodPicker onPick={setFood} />
  return (
    <AmountForm
      food={food}
      action={t(busy ? 'add.logging' : 'add.log')}
      busy={busy}
      onSubmit={(amount) => {
        onLog({ food: amount })
      }}
      onBack={() => {
        setFood(undefined)
      }}
    />
  )
}

/** Foods and recipes of the days that this device keeps. */
function AddKnown({ busy, onLog }: { busy: boolean; onLog: Log }) {
  const { t } = useTranslation()
  const days = useKept()?.days ?? {}
  const [known, setKnown] = useState<Entry>()
  const foods = lately(days)
  if (known) {
    return (
      <KnownForm
        known={known}
        busy={busy}
        onLog={onLog}
        onBack={() => {
          setKnown(undefined)
        }}
      />
    )
  }
  if (foods.length === 0) {
    return <p className="text-muted-foreground text-sm">{t('offline.noFoods')}</p>
  }
  return (
    <ul className="w-full divide-y rounded-lg border">
      {foods.map((food) => (
        <li key={food.id} className="flex items-center gap-3 px-4 py-2">
          <span className="min-w-0 flex-1 wrap-anywhere">
            <span className="font-medium">{food.name}</span>
            {food.brand && <span className="text-muted-foreground text-sm"> · {food.brand}</span>}
          </span>
          <Button
            variant="outline"
            aria-label={t('add.choose', { name: food.name })}
            onClick={() => {
              setKnown(food)
            }}
          >
            {t('diary.add')}
          </Button>
        </li>
      ))}
    </ul>
  )
}

function KnownForm({
  known,
  busy,
  onLog,
  onBack,
}: {
  known: Entry
  busy: boolean
  onLog: Log
  onBack: () => void
}) {
  const { t } = useTranslation()
  const [text, setText] = useState(known.amount === null ? '' : typedAmount(known.amount))
  const amount = parseAmount(text)
  const valid = !!amount && amount <= MOST_AMOUNT
  const { foodId, recipeId, measure } = known
  const eaten = valid ? changed(known, { meal: known.meal, amount }).nutrients : { energyKcal: 0 }
  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        focusWrong(event.currentTarget)
        if (!valid) return
        if (foodId) onLog({ food: { id: foodId, amount } })
        else if (recipeId) onLog({ recipe: { id: recipeId, portions: amount } })
      }}
    >
      <h2 className="font-semibold wrap-anywhere">{known.name}</h2>
      <AmountField
        label={measure ? `${t('diary.amount')} (${measure.toLowerCase()})` : t('diary.portions')}
        className="sm:max-w-60"
        value={text}
        error={valid ? undefined : t('form.number')}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
      <Facts label={t('foods.preview')} of={eaten} />
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={busy}>
          {t(busy ? 'add.logging' : 'add.log')}
        </Button>
        <Button variant="outline" onClick={onBack}>
          {t('foods.other')}
        </Button>
      </div>
    </form>
  )
}

function AddRecipe({ busy, onLog }: { busy: boolean; onLog: Log }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const recipes = useRecipes()
  const [recipe, setRecipe] = useState<RecipeSummary>()
  if (recipe) {
    return (
      <PortionForm
        recipe={recipe}
        busy={busy}
        onLog={onLog}
        onBack={() => {
          setRecipe(undefined)
        }}
      />
    )
  }
  if (recipes.isPending) return <Loading />
  if (!recipes.data) {
    return <LoadError error={recipes.error} retry={() => void recipes.refetch()} />
  }
  const all = recipes.data.pages.flatMap((page) => page.items)
  return (
    <div className="grid justify-items-start gap-4">
      {all.length === 0 ? (
        <p className="text-muted-foreground text-sm">{t('add.noRecipes')}</p>
      ) : (
        <ul className="w-full divide-y rounded-lg border">
          {all.map((option) => (
            <li key={option.id} className="flex items-center gap-3 px-4 py-2">
              <span className="min-w-0 flex-1 font-medium wrap-anywhere">{option.name}</span>
              {option.perPortion.energyKcal !== undefined && (
                <span className="text-muted-foreground text-sm tabular-nums">
                  {nutrient('energyKcal', option.perPortion.energyKcal)}
                </span>
              )}
              <Button
                variant="outline"
                aria-label={t('add.choose', { name: option.name })}
                onClick={() => {
                  setRecipe(option)
                }}
              >
                {t('diary.add')}
              </Button>
            </li>
          ))}
        </ul>
      )}
      <Problem error={recipes.error} />
      {recipes.hasNextPage && (
        <Button variant="outline" onClick={() => void recipes.fetchNextPage()}>
          {t('common.more')}
        </Button>
      )}
      <Button asChild variant="ghost">
        <Link to="/recipes/new">{t('add.newRecipe')}</Link>
      </Button>
    </div>
  )
}

function PortionForm({
  recipe,
  busy,
  onLog,
  onBack,
}: {
  recipe: RecipeSummary
  busy: boolean
  onLog: Log
  onBack: () => void
}) {
  const { t } = useTranslation()
  const [text, setText] = useState('1')
  const portions = parseAmount(text)
  const valid = !!portions && portions <= MOST_AMOUNT
  const eaten: Record<string, number> = {}
  for (const [key, amount] of Object.entries(recipe.perPortion)) {
    eaten[key] = amount * (portions ?? 0)
  }
  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        focusWrong(event.currentTarget)
        if (valid) onLog({ recipe: { id: recipe.id, portions } })
      }}
    >
      <h2 className="font-semibold wrap-anywhere">{recipe.name}</h2>
      <AmountField
        label={t('diary.portions')}
        className="sm:max-w-60"
        value={text}
        error={valid ? undefined : t('form.number')}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
      <Facts label={t('foods.preview')} of={eaten} />
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={busy}>
          {t(busy ? 'add.logging' : 'add.log')}
        </Button>
        <Button variant="outline" onClick={onBack}>
          {t('recipes.all')}
        </Button>
      </div>
    </form>
  )
}

function AddQuick({ busy, onLog }: { busy: boolean; onLog: Log }) {
  const { t } = useTranslation()
  const [name, setName] = useState('')
  const [texts, setTexts] = useState(NO_GOAL)
  const [checked, setChecked] = useState(false)
  return (
    <form
      noValidate
      className="grid gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        setChecked(true)
        focusWrong(event.currentTarget)
        const { goal, wrong } = readGoal(texts)
        const { energyKcal, ...macros } = goal
        if (wrong.size > 0 || energyKcal === undefined) return
        onLog({ quick: { energyKcal, ...macros, ...(name.trim() && { name: name.trim() }) } })
      }}
    >
      <p className="text-muted-foreground text-sm">{t('add.quickText')}</p>
      <Field
        label={t('form.name')}
        maxLength={200}
        value={name}
        onChange={(event) => {
          setName(event.target.value)
        }}
      />
      <GoalFields texts={texts} required={['energyKcal']} checked={checked} onChange={setTexts} />
      <Button type="submit" className="justify-self-start" disabled={busy}>
        {t(busy ? 'add.logging' : 'add.log')}
      </Button>
    </form>
  )
}
