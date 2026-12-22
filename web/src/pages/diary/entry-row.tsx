import { IconPencil, IconX } from '@tabler/icons-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Entry } from '@/api/client'
import { useChangeEntry, useRemoveEntry } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { MOST_AMOUNT } from '@/components/nutrition/amount-form'
import { AmountField, Choice } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { parseAmount, useAmounts } from '@/lib/amounts'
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
  const details = [entry.brand, amount].filter(Boolean).join(' · ')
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
  const [text, setText] = useState(String(entry.amount ?? ''))
  const [checked, setChecked] = useState(false)
  const amount = parseAmount(text)
  const valid = entry.amount === null || (!!amount && amount <= MOST_AMOUNT)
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
        if (!valid) return
        change.mutate(
          { id: entry.id, change: { meal, ...(amount && { amount }) } },
          { onSuccess: onDone },
        )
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
      {entry.amount !== null && (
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
