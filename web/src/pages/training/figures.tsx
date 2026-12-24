import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { FigureKind } from '@/api/client'
import { useFigures, useImportFile, useNoteFigure } from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountField, Choice, Field } from '@/components/nutrition/field'
import { HealthConsent, useHealthConsent } from '@/components/nutrition/health-consent'
import { LineChart } from '@/components/training/line-chart'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Label } from '@/components/ui/label'
import { parseAmount, useAmounts } from '@/lib/amounts'
import { formatDay, isDay, plusDays, today } from '@/lib/dates'

const KINDS = [
  'WEIGHT',
  'BODY_FAT',
  'WAIST',
  'HIPS',
  'CHEST',
  'ARM',
  'THIGH',
  'STEPS',
  'SLEEP',
  'RESTING_HEART_RATE',
] as const satisfies readonly FigureKind[]
const PERIODS = [30, 90, 365] as const

/** What a body can have, as the service sees it; sleep is typed in hours. */
const LIMITS: Record<FigureKind, readonly [number, number]> = {
  WEIGHT: [20, 500],
  BODY_FAT: [2, 75],
  WAIST: [30, 300],
  HIPS: [30, 300],
  CHEST: [30, 300],
  ARM: [10, 100],
  THIGH: [20, 150],
  STEPS: [0, 200_000],
  SLEEP: [0, 24],
  RESTING_HEART_RATE: [20, 200],
}

function useFigureText(kind: FigureKind) {
  const { t } = useTranslation()
  const { plain } = useAmounts()
  return (value: number) =>
    t(`figures.units.${kind}`, {
      value: kind === 'SLEEP' ? plain(value / 60, 1) : plain(value, kind === 'WEIGHT' ? 2 : 1),
    })
}

export function FiguresPage() {
  const { t } = useTranslation()
  const { agreed } = useHealthConsent()
  const [kind, setKind] = useState<FigureKind>('WEIGHT')
  const [days, setDays] = useState<number>(90)
  return (
    <>
      <PageHeading title={t('figures.title')} text={t('figures.text')} />
      <div className="grid grid-cols-1 gap-6">
        <div className="grid gap-4 sm:max-w-xl sm:grid-cols-2">
          <Choice
            label={t('figures.kind')}
            value={kind}
            onChange={(event) => {
              setKind(KINDS.find((one) => one === event.target.value) ?? 'WEIGHT')
            }}
          >
            {KINDS.map((one) => (
              <option key={one} value={one}>
                {t(`figures.kinds.${one}`)}
              </option>
            ))}
          </Choice>
          <Choice
            label={t('trends.period')}
            value={days}
            onChange={(event) => {
              setDays(Number(event.target.value))
            }}
          >
            {PERIODS.map((count) => (
              <option key={count} value={count}>
                {t('trends.days', { count })}
              </option>
            ))}
          </Choice>
        </div>
        <Course kind={kind} days={days} />
        {agreed ? (
          <>
            <Note key={kind} kind={kind} />
            <ImportFile />
          </>
        ) : (
          <HealthConsent before="training" />
        )}
      </div>
    </>
  )
}

function Course({ kind, days }: { kind: FigureKind; days: number }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const figures = useFigures(kind, plusDays(today(), 1 - days), plusDays(today(), 1))
  const note = useNoteFigure(kind)
  const text = useFigureText(kind)
  if (figures.isPending) return <Loading />
  if (!figures.data) {
    return <LoadError error={figures.error} retry={() => void figures.refetch()} />
  }
  const last = figures.data.at(-1)
  if (!last) {
    return (
      <Card>
        <p className="text-muted-foreground p-10 text-center">{t('figures.empty')}</p>
      </Card>
    )
  }
  const day = formatDay(last.on, region, { day: 'numeric', month: 'long' })
  return (
    <Card>
      <CardContent className="grid gap-4">
        <LineChart title={t(`figures.kinds.${kind}`)} points={figures.data} format={text} />
        <div className="flex flex-wrap items-center gap-3 text-sm">
          <p>
            {t('figures.latest', { value: text(last.value), day })} (
            {t(`figures.sources.${last.source}`)})
          </p>
          <ConfirmButton
            label={t('figures.delete', { day })}
            question={t('figures.deleteQuestion', { value: text(last.value), day })}
            disabled={note.isPending}
            onConfirm={() => {
              note.mutate({ on: last.on, value: null })
            }}
          >
            {t('form.remove')}
          </ConfirmButton>
        </div>
        <Problem error={note.error} />
      </CardContent>
    </Card>
  )
}

function Note({ kind }: { kind: FigureKind }) {
  const { t } = useTranslation()
  const { plain } = useAmounts()
  const note = useNoteFigure(kind)
  const [on, setOn] = useState(today())
  const [typed, setTyped] = useState('')
  const [checked, setChecked] = useState(false)
  const [least, most] = LIMITS[kind]
  const value = parseAmount(typed)
  const right = value !== undefined && value >= least && value <= most
  return (
    <FormCard
      title={t('figures.note')}
      action={t('form.save')}
      sending={note}
      onSubmit={() => {
        setChecked(true)
        if (!right || !isDay(on)) return
        note.mutate(
          { on, value: kind === 'SLEEP' ? Math.round(value * 60) : value },
          {
            onSuccess: () => {
              setTyped('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <AmountField
          label={t(`figures.fields.${kind}`)}
          value={typed}
          error={
            checked && !right
              ? t('figures.between', { least: plain(least), most: plain(most) })
              : undefined
          }
          onChange={(event) => {
            setTyped(event.target.value)
          }}
        />
        <Field
          type="date"
          label={t('training.day')}
          max={today()}
          value={on}
          error={checked && !isDay(on) ? t('form.required') : undefined}
          onChange={(event) => {
            setOn(event.target.value)
          }}
        />
      </div>
    </FormCard>
  )
}

const MOST_BYTES = 200_000_000

function ImportFile() {
  const { t } = useTranslation()
  const upload = useImportFile()
  const [file, setFile] = useState<File>()
  const tooLarge = file !== undefined && file.size > MOST_BYTES
  const found = upload.data
  return (
    <Card>
      <CardContent className="grid grid-cols-1 justify-items-start gap-4">
        <h2 className="font-semibold">{t('import.title')}</h2>
        <p className="text-sm">{t('import.text')}</p>
        <ul className="text-muted-foreground list-disc pl-5 text-sm">
          <li>{t('import.apple')}</li>
          <li>{t('import.watch')}</li>
        </ul>
        <div className="grid max-w-full grid-cols-1 gap-2">
          <Label htmlFor="health-file">{t('import.file')}</Label>
          <input
            id="health-file"
            type="file"
            accept=".zip,.xml,.fit,.gpx"
            className="focus-visible:ring-ring/60 file:border-input file:bg-card max-w-full rounded-full text-sm outline-none file:mr-3 file:min-h-10 file:rounded-full file:border file:px-4 file:font-medium focus-visible:ring-[3px]"
            onChange={(event) => {
              setFile(event.target.files?.[0])
              upload.reset()
            }}
          />
        </div>
        <Button
          disabled={!file || tooLarge || upload.isPending}
          onClick={() => {
            if (file) upload.mutate(file)
          }}
        >
          {t(upload.isPending ? 'import.sending' : 'import.send')}
        </Button>
        <p role="status" className="text-sm empty:hidden">
          {found &&
            (found.workouts + found.figures > 0
              ? t('import.done', {
                  workouts: t('import.workouts', { count: found.workouts }),
                  figures: t('import.figures', { count: found.figures }),
                })
              : t('import.nothingNew'))}
        </p>
        {tooLarge && (
          <p role="alert" className="text-destructive text-sm">
            {t('problem.tooLarge')}
          </p>
        )}
        <Problem error={upload.error} />
      </CardContent>
    </Card>
  )
}
