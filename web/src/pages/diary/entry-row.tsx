import { IconPencil, IconX } from '@tabler/icons-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Entry } from '@/api/client'
import { useChangeEntry, useRemoveEntry } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { MOST_AMOUNT } from '@/components/nutrition/amount-form'
import { AmountField, Choice, Field, focusWrong } from '@/components/nutrition/field'
import { GoalFields, readGoal } from '@/components/nutrition/goal-fields'
import { Button } from '@/components/ui/button'
import { parseAmount, typedAmount, useAmounts, type GoalKey } from '@/lib/amounts'
import { isWaiting } from '@/offline/changes'
import { isMeal, MEALS } from './meals'

export function EntryRow({ entry, canChange }: { entry: Entry; canChange: boolean }) {
  const { t } = useTranslation()
  const { plain, nutrient } = useAmounts()
  const [editing, setEditing] = useState(false)
  const remove = useRemoveEntry()
  const name = entry.name ?? t('diary.quick')
  const amount =
    entry.amount === null
      ? undefined
      : entry.kind === 'RECIPE'
        ? t('diary.portionsOf', { count: entry.amount })
        : `${plain(entry.amount)} ${(entry.measure ?? '').toLowerCase()}`
  const waits = isWaiting(entry) && t('offline.entry')
  const details = [entry.brand, amount, waits].filter(Boolean).join(' · ')
  return (
    <li className="grid gap-3 py-2">
      <div className="flex items-center gap-1">
        <div className="min-w-0 flex-1 wrap-anywhere">
          <p className="font-medium">{name}</p>
          {details && <p className="text-muted-foreground text-sm">{details}</p>}
        </div>
        <span className="px-2 text-sm tabular-nums">
          {entry.nutrients.energyKcal === undefined
            ? '–'
            : nutrient('energyKcal', entry.nutrients.energyKcal)}
        </span>
        {canChange && (
          <Button
            variant="ghost"
            size="icon"
            aria-label={t('diary.edit', { name })}
            aria-expanded={editing}
            onClick={() => {
              setEditing(!editing)
            }}
          >
            <IconPencil aria-hidden />
          </Button>
        )}
        <Button
          variant="ghost"
          size="icon"
          aria-label={t('diary.removeName', { name })}
          disabled={remove.isPending}
          onClick={() => {
            remove.mutate(entry.id)
          }}
        >
          <IconX aria-hidden />
        </Button>
      </div>
      {remove.error && (
        <p role="alert" className="text-destructive text-sm">
          {t(messageOf(remove.error))}
        </p>
      )}
      {editing && (
        <EditEntry
          entry={entry}
          onDone={() => {
            setEditing(false)
          }}
        />
      )}
    </li>
  )
}

function EditEntry({ entry, onDone }: { entry: Entry; onDone: () => void }) {
  const { t } = useTranslation()
  const change = useChangeEntry()
  const [meal, setMeal] = useState(entry.meal)
  const [text, setText] = useState(entry.amount === null ? '' : typedAmount(entry.amount))
  const [checked, setChecked] = useState(false)
  const [quickName, setQuickName] = useState(entry.name ?? '')
  const [texts, setTexts] = useState(() => {
    const textOf = (key: GoalKey) => {
      const had = entry.nutrients[key]
      return had === undefined ? '' : typedAmount(had)
    }
    return {
      energyKcal: textOf('energyKcal'),
      proteinG: textOf('proteinG'),
      carbohydrateG: textOf('carbohydrateG'),
      fatG: textOf('fatG'),
    }
  })
  const amount = parseAmount(text)
  const isQuick = entry.kind === 'QUICK'
  const valid = !!amount && amount <= MOST_AMOUNT
  const changed = () => {
    if (!isQuick) return valid ? { meal, amount } : undefined
    const { goal, wrong } = readGoal(texts)
    const { energyKcal, ...macros } = goal
    if (wrong.size > 0 || energyKcal === undefined) return undefined
    const named = quickName.trim() && { name: quickName.trim() }
    return { meal, quick: { energyKcal, ...macros, ...named } }
  }
  const label =
    entry.kind === 'RECIPE'
      ? t('diary.portions')
      : `${t('diary.amount')} (${(entry.measure ?? '').toLowerCase()})`
  return (
    <form
      noValidate
      className="bg-muted grid gap-3 rounded-lg p-4 sm:grid-cols-[1fr_1fr_auto] sm:items-end"
      onSubmit={(event) => {
        event.preventDefault()
        setChecked(true)
        focusWrong(event.currentTarget)
        const next = changed()
        if (next) change.mutate({ id: entry.id, change: next }, { onSuccess: onDone })
      }}
    >
      <Choice
        label={t('diary.meal')}
        value={meal}
        onChange={(event) => {
          if (isMeal(event.target.value)) setMeal(event.target.value)
        }}
      >
        {MEALS.map((option) => (
          <option key={option} value={option}>
            {t(`meal.${option}`)}
          </option>
        ))}
      </Choice>
      {isQuick ? (
        <>
          <Field
            label={t('form.name')}
            maxLength={200}
            value={quickName}
            onChange={(event) => {
              setQuickName(event.target.value)
            }}
          />
          <div className="sm:col-span-3">
            <GoalFields
              texts={texts}
              required={['energyKcal']}
              checked={checked}
              onChange={setTexts}
            />
          </div>
        </>
      ) : (
        <AmountField
          label={label}
          value={text}
          error={checked && !valid ? t('form.number') : undefined}
          onChange={(event) => {
            setText(event.target.value)
          }}
        />
      )}
      <Button type="submit" className="justify-self-start" disabled={change.isPending}>
        {t(change.isPending ? 'form.saving' : 'form.save')}
      </Button>
      {change.error && (
        <p role="alert" className="text-destructive text-sm sm:col-span-3">
          {t(messageOf(change.error))}
        </p>
      )}
    </form>
  )
}
