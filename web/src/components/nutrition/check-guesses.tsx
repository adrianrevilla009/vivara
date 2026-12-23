import { IconX } from '@tabler/icons-react'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Analysis, Candidate, Food, Meal } from '@/api/client'
import { useFoodsNamed } from '@/api/nutrition'
import { useConfirm, useJudge, type Confirmed, type Fate } from '@/api/photo-analysis'
import { Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { parseAmount, useAmounts } from '@/lib/amounts'
import { AmountField, focusWrong } from './field'
import { FoodPicker } from './food-picker'
import { Words } from './words'

/** Below this the page says that the model was not sure. */
const UNSURE = 60
const HEAVIEST = 5000
const LONGEST_NAME = 100

/** What the person made of one guess. */
interface Row {
  key: string
  grams: string
  /** Instead of what the catalog finds under the name. */
  chosen?: Food
  isOut?: boolean
  /** What became of it in the diary. */
  fate?: Fate
}

/** It is in the diary, or may be. */
const isFixed = ({ fate }: Row) => fate === 'sent' || fate === 'logged'

/** Whole grams that the services accept, or nothing. */
function gramsOf(text: string): number | undefined {
  const grams = Math.round(parseAmount(text) ?? 0)
  return grams >= 1 && grams <= HEAVIEST ? grams : undefined
}

/** Nothing gets into the diary before the person has looked at it here. */
export function CheckGuesses(props: {
  analysis: Analysis
  date: string
  meal: Meal
  /** A correction is on its way. */
  asking: boolean
  problem: Error | null
  onCorrect: (text: string) => void
  onLogging: () => void
  onDone: () => void
  onRestart: () => void
}) {
  const { t } = useTranslation()
  const { id, candidates } = props.analysis
  const [rows, setRows] = useState(() =>
    candidates.map(({ grams }): Row => ({ key: crypto.randomUUID(), grams: `${grams}` })),
  )
  const matches = useFoodsNamed(candidates.map(({ name }) => name))
  const [picking, setPicking] = useState<string>()
  const [text, setText] = useState('')
  const change = (key: string, by: Partial<Row>) => {
    setRows((before) => before.map((row) => (row.key === key ? { ...row, ...by } : row)))
  }
  const confirm = useConfirm(props.date, props.meal, (key, fate) => {
    change(key, { fate })
    if (fate !== 'refused') props.onLogging()
  })
  const judge = useJudge()

  if (picking !== undefined) {
    return (
      <div className="grid gap-4">
        <FoodPicker
          onPick={(chosen) => {
            change(picking, { chosen })
            setPicking(undefined)
          }}
        />
        <Button
          variant="outline"
          className="justify-self-start"
          onClick={() => {
            setPicking(undefined)
          }}
        >
          {t('common.cancel')}
        </Button>
      </div>
    )
  }

  const kept = candidates.flatMap((candidate, index) => {
    const row = rows[index]
    return row && !row.isOut ? [{ candidate, index, row, food: row.chosen ?? matches[index] }] : []
  })
  const foods = kept.flatMap(({ candidate, index, row, food }): Confirmed[] => {
    const grams = gramsOf(row.grams)
    const name = (row.chosen?.name ?? candidate.name).slice(0, LONGEST_NAME)
    const isLogged = row.fate === 'logged'
    return food && grams ? [{ key: row.key, candidate: index, name, food, grams, isLogged }] : []
  })
  const isBusy = props.asking || confirm.isPending
  return (
    <div className="grid gap-5">
      <form
        noValidate
        className="grid gap-4"
        onSubmit={(event) => {
          event.preventDefault()
          focusWrong(event.currentTarget)
          if (foods.length === kept.length) {
            confirm.mutate({ id, foods }, { onSuccess: props.onDone })
          }
        }}
      >
        <div>
          <h2 className="font-semibold">{t('scan.found')}</h2>
          <p className="text-muted-foreground text-sm">{t('scan.guess')}</p>
        </div>
        <ul className="divide-y rounded-lg border">
          {kept.map(({ candidate, row, food }) => (
            <Guess
              key={row.key}
              candidate={candidate}
              row={row}
              food={food}
              isFixed={confirm.isPending || isFixed(row)}
              onChange={(by) => {
                change(row.key, by)
              }}
              onPick={() => {
                setPicking(row.key)
              }}
            />
          ))}
        </ul>
        <Problem error={confirm.error} />
        <div className="flex flex-wrap gap-3">
          <Button
            type="submit"
            disabled={isBusy || kept.length === 0 || kept.some(({ food }) => food === undefined)}
          >
            {confirm.isPending ? t('add.logging') : t('scan.log', { count: kept.length })}
          </Button>
          <Button
            variant="ghost"
            disabled={isBusy}
            onClick={() => {
              // Everything was wrong, and that is worth knowing too.
              if (kept.length === 0) void judge(id, [])
              props.onRestart()
            }}
          >
            {t('scan.again')}
          </Button>
        </div>
      </form>
      <Words
        label={t('scan.wrong')}
        example={t('scan.wrongExample')}
        action={t('scan.correct')}
        busy={isBusy || rows.some(isFixed)}
        text={text}
        onText={setText}
        onSend={() => {
          props.onCorrect(text.trim())
        }}
      />
      <Problem error={props.problem} />
    </div>
  )
}

function Guess(props: {
  candidate: Candidate
  row: Row
  /** Null when the catalog has none, undefined while it is asked. */
  food: Food | null | undefined
  isFixed: boolean
  onChange: (by: Partial<Row>) => void
  onPick: () => void
}) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const { candidate, row, food, isFixed } = props
  const { name } = candidate
  const grams = gramsOf(row.grams)
  const isUnsure = candidate.confidence < UNSURE && !row.chosen
  return (
    <li className="grid grid-cols-[1fr_auto] items-start gap-3 px-4 py-3 sm:grid-cols-[1fr_11rem_auto]">
      <div className="col-span-2 min-w-0 wrap-anywhere sm:col-span-1">
        <p className="font-medium">
          {row.chosen?.name ?? name}
          {isUnsure && (
            <span className="text-muted-foreground font-normal"> · {t('scan.unsure')}</span>
          )}
        </p>
        {food === undefined && (
          <p role="status" className="text-muted-foreground text-sm">
            {t('common.loading')}
          </p>
        )}
        {food === null && (
          <p role="alert" className="text-destructive text-sm">
            {t('scan.noMatch')}
          </p>
        )}
        {food && (
          <p className="text-muted-foreground text-sm tabular-nums">
            {[
              food.name,
              food.brand,
              grams && nutrient('energyKcal', (food.nutrition.energyKcal * grams) / 100),
            ]
              .filter(Boolean)
              .join(' · ')}
          </p>
        )}
        {row.fate === 'logged' ? (
          <p className="text-sm">{t('scan.logged')}</p>
        ) : (
          <Button
            variant="ghost"
            className="-ml-3"
            aria-label={t('scan.change', { name })}
            disabled={isFixed}
            onClick={props.onPick}
          >
            {t('foods.other')}
          </Button>
        )}
      </div>
      <AmountField
        label={t('scan.grams', { name })}
        value={row.grams}
        disabled={isFixed}
        error={grams ? undefined : t('form.number')}
        onChange={(event) => {
          props.onChange({ grams: event.target.value })
        }}
      />
      <Button
        variant="ghost"
        size="icon"
        className="mt-6"
        aria-label={t('scan.remove', { name })}
        disabled={isFixed}
        onClick={() => {
          props.onChange({ isOut: true })
        }}
      >
        <IconX aria-hidden />
      </Button>
    </li>
  )
}
