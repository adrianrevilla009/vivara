import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Scoring, Wod } from '@/api/client'
import { usePublishWod, useWithdrawWod, useWodResult, useWods } from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Choice, Field } from '@/components/nutrition/field'
import { HealthConsent, useHealthConsent } from '@/components/nutrition/health-consent'
import { Leaderboard, VisibilityForm } from '@/components/training/leaderboard'
import { useScore } from '@/components/training/score-fields'
import { TrainingPage } from '@/components/training/training-page'
import { useWeek, WeekPicker } from '@/components/training/week-picker'
import { useTrainingWords } from '@/components/training/words'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { WordsField } from '@/components/words-field'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, today } from '@/lib/dates'
import { useActive } from '@/tenancy/active'

export const SCORINGS = ['TIME', 'ROUNDS', 'REPS', 'LOAD'] as const satisfies readonly Scoring[]

export function WodsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const { agreed } = useHealthConsent()
  const { from, to } = useWeek()
  const wods = useWods(from, to)
  return (
    <TrainingPage title={t('wods.title')} text={t('wods.text')}>
      <WeekPicker at="/training/wods" from={from} to={to} />
      {wods.isPending && <Loading />}
      {wods.isError && !wods.data && (
        <LoadError error={wods.error} retry={() => void wods.refetch()} />
      )}
      {wods.data?.length === 0 && (
        <Card>
          <p className="text-muted-foreground p-10 text-center">{t('wods.empty')}</p>
        </Card>
      )}
      {wods.data?.map((wod) => (
        <WodCard key={wod.id} wod={wod} />
      ))}
      {may('training:manage') && <Publish />}
      {agreed ? <VisibilityForm /> : <HealthConsent before="training" />}
    </TrainingPage>
  )
}

function WodCard({ wod }: { wod: Wod }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { may } = useActive()
  const { agreed } = useHealthConsent()
  const { score } = useTrainingWords()
  const withdraw = useWithdrawWod()
  const [opened, setOpened] = useState(false)
  return (
    <Card>
      <CardContent>
        <article aria-label={wod.title} className="grid gap-4">
          <div className="flex flex-wrap items-start gap-3">
            <div>
              <h3 className="text-lg font-semibold">{wod.title}</h3>
              <p className="text-muted-foreground text-sm">
                {formatDay(wod.on, region)} · {t(`wods.scorings.${wod.scoring}`)}
              </p>
            </div>
            {may('training:manage') && (
              <div className="ml-auto">
                <ConfirmButton
                  label={t('wods.withdraw', { title: wod.title })}
                  question={t('wods.withdrawQuestion')}
                  disabled={withdraw.isPending}
                  onConfirm={() => {
                    withdraw.mutate(wod.id)
                  }}
                >
                  {t('form.remove')}
                </ConfirmButton>
              </div>
            )}
          </div>
          <Problem error={withdraw.error} />
          <p className="whitespace-pre-line wrap-anywhere">{wod.text}</p>
          {wod.mine && (
            <p>
              {t('wods.mine')}{' '}
              <strong>{score(wod.scoring, wod.mine.value, wod.mine.finished)}</strong>{' '}
              {wod.mine.scaled && `(${t('training.scaled')})`}
            </p>
          )}
          {/* Nobody has done tomorrow's workout. */}
          {agreed && wod.on <= today() && <MyResult key={wod.mine?.id ?? 'none'} wod={wod} />}
          <details
            onToggle={(event) => {
              setOpened(event.currentTarget.open)
            }}
          >
            <summary className="focus-visible:ring-ring/60 w-fit cursor-pointer rounded text-sm font-medium outline-none focus-visible:ring-[3px]">
              {t('leaderboard.title')}
            </summary>
            <div className="pt-3">{opened && <Leaderboard of={{ wod: wod.id }} />}</div>
          </details>
        </article>
      </CardContent>
    </Card>
  )
}

function MyResult({ wod }: { wod: Wod }) {
  const { t } = useTranslation()
  const note = useWodResult(wod.id)
  const score = useScore(wod.scoring, wod.mine)
  const [open, setOpen] = useState(false)
  const [checked, setChecked] = useState(false)
  if (!open) {
    return (
      <Button
        variant={wod.mine ? 'outline' : 'default'}
        className="justify-self-start"
        onClick={() => {
          setOpen(true)
        }}
      >
        {t(wod.mine ? 'wods.changeResult' : 'wods.noteResult')}
      </Button>
    )
  }
  return (
    <form
      noValidate
      aria-label={t('wods.result')}
      className="grid max-w-md gap-4"
      onSubmit={(event) => {
        event.preventDefault()
        setChecked(true)
        const result = score.read()
        if (!result) return
        note.mutate(result, {
          onSuccess: () => {
            setOpen(false)
          },
        })
      }}
    >
      {score.fields(checked)}
      <Problem error={note.error} />
      <div className="flex flex-wrap gap-3">
        <Button type="submit" disabled={note.isPending}>
          {t(note.isPending ? 'form.saving' : 'form.save')}
        </Button>
        <Button
          variant="outline"
          onClick={() => {
            setOpen(false)
          }}
        >
          {t('common.cancel')}
        </Button>
        {wod.mine && (
          <Button
            variant="outline"
            disabled={note.isPending}
            onClick={() => {
              note.mutate(null)
            }}
          >
            {t('wods.deleteResult')}
          </Button>
        )}
      </div>
    </form>
  )
}

function Publish() {
  const { t } = useTranslation()
  const publish = usePublishWod()
  const [on, setOn] = useState(today())
  const [title, setTitle] = useState('')
  const [text, setText] = useState('')
  const [scoring, setScoring] = useState<Scoring>('TIME')
  const [checked, setChecked] = useState(false)
  return (
    <FormCard
      title={t('wods.new')}
      action={t('wods.publish')}
      sending={publish}
      onSubmit={() => {
        setChecked(true)
        if (!isDay(on) || !title.trim() || !text.trim()) return
        publish.mutate(
          { on, title: title.trim(), text: text.trim(), scoring },
          {
            onSuccess: () => {
              setTitle('')
              setText('')
              setChecked(false)
            },
          },
        )
      }}
    >
      <div className="grid gap-4 sm:grid-cols-[1fr_12rem_14rem]">
        <Field
          label={t('training.name')}
          maxLength={80}
          value={title}
          error={checked && !title.trim() ? t('form.required') : undefined}
          onChange={(event) => {
            setTitle(event.target.value)
          }}
        />
        <Field
          type="date"
          label={t('training.day')}
          value={on}
          error={checked && !isDay(on) ? t('form.required') : undefined}
          onChange={(event) => {
            setOn(event.target.value)
          }}
        />
        <Choice
          label={t('wods.scoring')}
          value={scoring}
          onChange={(event) => {
            setScoring(SCORINGS.find((one) => one === event.target.value) ?? 'TIME')
          }}
        >
          {SCORINGS.map((one) => (
            <option key={one} value={one}>
              {t(`wods.scorings.${one}`)}
            </option>
          ))}
        </Choice>
      </div>
      <WordsField
        label={t('wods.what')}
        placeholder={t('wods.whatPlaceholder')}
        rows={6}
        maxLength={2000}
        aria-invalid={checked && !text.trim()}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
      />
      {checked && !text.trim() && (
        <p role="alert" className="text-destructive text-sm">
          {t('wods.noText')}
        </p>
      )}
    </FormCard>
  )
}
