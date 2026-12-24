import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import type { Result, Scoring } from '@/api/client'
import {
  useBenchmarkResult,
  useBenchmarkResults,
  useBenchmarks,
  useDeleteBenchmarkResult,
} from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { HealthConsent, useHealthConsent } from '@/components/nutrition/health-consent'
import { Leaderboard, VisibilityForm } from '@/components/training/leaderboard'
import { Check, useScore } from '@/components/training/score-fields'
import { TrainingPage } from '@/components/training/training-page'
import { useTrainingWords } from '@/components/training/words'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatTime, parseTime } from '@/lib/clock'
import { formatDay, isDay, today } from '@/lib/dates'

/** Those with a text here. One that the service adds later shows its code until it has one. */
const TOLD = [
  'FRAN',
  'GRACE',
  'HELEN',
  'DIANE',
  'KAREN',
  'ANNIE',
  'MURPH',
  'CINDY',
  'HYROX',
] as const
const SEGMENTS = [
  'SKI_ERG',
  'SLED_PUSH',
  'SLED_PULL',
  'BURPEE_BROAD_JUMPS',
  'ROWING',
  'FARMERS_CARRY',
  'SANDBAG_LUNGES',
  'WALL_BALLS',
  'ROXZONE',
] as const

const nameOf = (code: string) =>
  code === 'HYROX' ? code : code.charAt(0) + code.slice(1).toLowerCase()

function useBenchmarkWords() {
  const { t } = useTranslation()
  return {
    whatIs: (code: string) => {
      const told = TOLD.find((one) => one === code)
      return told ? t(`benchmarks.what.${told}`) : ''
    },
    segment: (name: string) => {
      const station = SEGMENTS.find((one) => one === name)
      if (station) return t(`benchmarks.segments.${station}`)
      return t('benchmarks.segments.RUN', { number: name.replace('RUN_', '') })
    },
  }
}

export function BenchmarksPage() {
  const { t } = useTranslation()
  const benchmarks = useBenchmarks()
  const { whatIs } = useBenchmarkWords()
  return (
    <TrainingPage title={t('benchmarks.title')} text={t('benchmarks.text')}>
      {benchmarks.isPending && <Loading />}
      {benchmarks.isError && !benchmarks.data && (
        <LoadError error={benchmarks.error} retry={() => void benchmarks.refetch()} />
      )}
      <ul className="grid gap-4 sm:grid-cols-2">
        {benchmarks.data?.map(({ code, scoring }) => (
          <li key={code}>
            <Card className="h-full">
              <CardContent className="grid content-start gap-2">
                <h2 className="font-semibold">
                  <Link
                    to={`/training/benchmarks/${code}`}
                    className="focus-visible:ring-ring/60 rounded underline underline-offset-4 outline-none focus-visible:ring-[3px]"
                  >
                    {nameOf(code)}
                  </Link>
                </h2>
                <p className="text-sm whitespace-pre-line">{whatIs(code)}</p>
                <p className="text-muted-foreground text-sm">{t(`wods.scorings.${scoring}`)}</p>
              </CardContent>
            </Card>
          </li>
        ))}
      </ul>
    </TrainingPage>
  )
}

export function BenchmarkPage() {
  const { t } = useTranslation()
  const { code = '' } = useParams()
  const benchmarks = useBenchmarks()
  const benchmark = benchmarks.data?.find((one) => one.code === code)
  const { whatIs } = useBenchmarkWords()
  const { agreed } = useHealthConsent()
  return (
    <TrainingPage title={nameOf(code)} text={whatIs(code)}>
      {benchmarks.isPending && <Loading />}
      {benchmarks.isError && !benchmarks.data && (
        <LoadError error={benchmarks.error} retry={() => void benchmarks.refetch()} />
      )}
      {benchmarks.data && !benchmark && <p role="alert">{t('problem.gone')}</p>}
      {benchmark && (
        <>
          {!agreed && <HealthConsent before="training" />}
          {agreed && benchmark.segments.length > 0 && (
            <SplitsForm code={code} segments={benchmark.segments} />
          )}
          {agreed && benchmark.segments.length === 0 && (
            <ScoreForm code={code} scoring={benchmark.scoring} />
          )}
          <MyResults code={code} scoring={benchmark.scoring} segments={benchmark.segments} />
          <Card>
            <CardContent className="grid gap-3">
              <h2 className="font-semibold">{t('leaderboard.title')}</h2>
              <Leaderboard of={{ benchmark: code }} />
            </CardContent>
          </Card>
          {agreed && <VisibilityForm />}
        </>
      )}
    </TrainingPage>
  )
}

function ScoreForm({ code, scoring }: { code: string; scoring: Scoring }) {
  const { t } = useTranslation()
  const note = useBenchmarkResult(code)
  const score = useScore(scoring)
  const [on, setOn] = useState(today())
  const [checked, setChecked] = useState(false)
  return (
    <FormCard
      title={t('benchmarks.new')}
      action={t('form.save')}
      sending={note}
      onSubmit={() => {
        setChecked(true)
        const result = score.read()
        if (result && isDay(on)) note.mutate({ on, ...result })
      }}
    >
      <Day on={on} onChange={setOn} />
      {score.fields(checked)}
    </FormCard>
  )
}

/** A race: the time of each part, and their sum. Without the parts the total is enough. */
function SplitsForm({ code, segments }: { code: string; segments: string[] }) {
  const { t } = useTranslation()
  const { segment } = useBenchmarkWords()
  const note = useBenchmarkResult(code)
  const [on, setOn] = useState(today())
  const [whole, setWhole] = useState('')
  const [parts, setParts] = useState(segments.map(() => ''))
  const [scaled, setScaled] = useState(false)
  const [checked, setChecked] = useState(false)
  const splits = parts.map((text) => (text.trim() ? parseTime(text) : 0))
  const some = parts.some((text) => text.trim())
  const known = splits.filter((one) => one !== undefined)
  const sum = known.reduce((all, one) => all + one, 0)
  const total = parseTime(whole)
  return (
    <FormCard
      title={t('benchmarks.new')}
      action={t('form.save')}
      sending={note}
      onSubmit={() => {
        setChecked(true)
        if (!isDay(on)) return
        const result = some ? { splits: known } : { value: total ?? 0 }
        const right = some ? known.length === segments.length && sum > 0 : total !== undefined
        if (right) note.mutate({ on, finished: true, scaled, ...result })
      }}
    >
      <div className="grid gap-4 sm:grid-cols-2">
        <Day on={on} onChange={setOn} />
        <Field
          label={t('benchmarks.total')}
          placeholder="1:12:30"
          disabled={some}
          value={some ? formatTime(sum) : whole}
          error={checked && !some && !total ? t('training.wrongTime') : undefined}
          onChange={(event) => {
            setWhole(event.target.value)
          }}
        />
      </div>
      <fieldset>
        <legend className="mb-1 text-sm font-medium">{t('benchmarks.splits')}</legend>
        <p className="text-muted-foreground mb-3 text-sm">{t('benchmarks.splitsText')}</p>
        <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
          {segments.map((name, index) => (
            <Field
              key={name}
              label={segment(name)}
              placeholder="4:30"
              value={parts[index]}
              error={checked && splits[index] === undefined ? t('training.wrongTime') : undefined}
              onChange={(event) => {
                setParts(parts.map((one, i) => (i === index ? event.target.value : one)))
              }}
            />
          ))}
        </div>
      </fieldset>
      <Check label={t('training.wasScaled')} checked={scaled} onChange={setScaled} />
    </FormCard>
  )
}

function Day({ on, onChange }: { on: string; onChange: (on: string) => void }) {
  const { t } = useTranslation()
  return (
    <Field
      type="date"
      label={t('training.day')}
      max={today()}
      value={on}
      error={isDay(on) ? undefined : t('form.required')}
      onChange={(event) => {
        onChange(event.target.value)
      }}
    />
  )
}

function MyResults({
  code,
  scoring,
  segments,
}: {
  code: string
  scoring: Scoring
  segments: string[]
}) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const results = useBenchmarkResults(code)
  const { score } = useTrainingWords()
  const { segment } = useBenchmarkWords()
  const remove = useDeleteBenchmarkResult(code)
  const day = (on: string) =>
    formatDay(on, region, { day: 'numeric', month: 'long', year: 'numeric' })
  return (
    <Card>
      <CardContent className="grid gap-3">
        <h2 className="font-semibold">{t('benchmarks.mine')}</h2>
        {results.isPending && <Loading />}
        {results.isError && !results.data && (
          <LoadError error={results.error} retry={() => void results.refetch()} />
        )}
        {results.data?.length === 0 && (
          <p className="text-muted-foreground text-sm">{t('benchmarks.none')}</p>
        )}
        <Problem error={remove.error} />
        <ul className="divide-y">
          {results.data?.map((result: Result) => (
            <li key={result.id} className="grid gap-2 py-3 first:pt-0 last:pb-0">
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
                <strong className="tabular-nums">
                  {score(scoring, result.value, result.finished)}
                </strong>
                {result.scaled && <span className="text-sm">{t('training.scaled')}</span>}
                <span className="text-muted-foreground text-sm">{day(result.on)}</span>
                <div className="ml-auto">
                  <ConfirmButton
                    label={t('benchmarks.delete', { day: day(result.on) })}
                    question={t('benchmarks.deleteQuestion')}
                    disabled={remove.isPending}
                    onConfirm={() => {
                      remove.mutate(result.id)
                    }}
                  >
                    {t('form.remove')}
                  </ConfirmButton>
                </div>
              </div>
              {result.splits.length > 0 && (
                <details className="text-sm">
                  <summary className="focus-visible:ring-ring/60 w-fit cursor-pointer rounded outline-none focus-visible:ring-[3px]">
                    {t('benchmarks.splits')}
                  </summary>
                  <dl className="mt-2 grid grid-cols-[1fr_auto] gap-x-6 gap-y-1 sm:max-w-sm">
                    {segments.map((name, index) => (
                      <div key={name} className="contents">
                        <dt>{segment(name)}</dt>
                        <dd className="text-right tabular-nums">
                          {formatTime(result.splits[index] ?? 0)}
                        </dd>
                      </div>
                    ))}
                  </dl>
                </details>
              )}
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  )
}
