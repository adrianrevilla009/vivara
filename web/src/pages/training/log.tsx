import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import type { BestSet, Exercise, NewWorkout, PlannedWork, Workout } from '@/api/client'
import {
  useChangeWorkout,
  useDeleteWorkout,
  useLogWorkout,
  useMyPrograms,
  useWorkout,
} from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { HealthConsent, useHealthConsent } from '@/components/nutrition/health-consent'
import {
  AmountFields,
  ExerciseChoice,
  noSet,
  readSet,
  typedSet,
  type SetTexts,
} from '@/components/training/set-fields'
import { TrainingPage } from '@/components/training/training-page'
import { useExerciseNames, useTrainingWords } from '@/components/training/words'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { WordsField } from '@/components/words-field'
import { useAmounts } from '@/lib/amounts'
import { formatTime, parseTime } from '@/lib/clock'
import { isDay, today } from '@/lib/dates'

const MOST_SETS = 200

/** What a form starts with. */
interface Start {
  on: string
  title: string
  seconds?: number | null | undefined
  note: string
  sets: SetTexts[]
}

/** Every set gets its own row, because people do not always lift what was planned. */
const setsOf = (work: PlannedWork[]) =>
  work.flatMap(({ sets, ...set }) => Array.from({ length: sets }, () => typedSet(set)))

export function LogWorkoutPage() {
  const { t } = useTranslation()
  const { agreed } = useHealthConsent()
  const [records, setRecords] = useState<BestSet[]>()
  return (
    <TrainingPage title={t('training.log')} text={t('training.logText')}>
      {records ? (
        <Done records={records} />
      ) : agreed ? (
        <New onLogged={setRecords} />
      ) : (
        <HealthConsent before="training" />
      )}
    </TrainingPage>
  )
}

function New({ onLogged }: { onLogged: (records: BestSet[]) => void }) {
  const [asked] = useSearchParams()
  const program = asked.get('program')
  const place = Number(asked.get('session'))
  const { exercises } = useExerciseNames()
  const programs = useMyPrograms()
  const log = useLogWorkout()
  if (exercises.isPending || (program && programs.isPending)) return <Loading />
  if (!exercises.data) {
    return <LoadError error={exercises.error} retry={() => void exercises.refetch()} />
  }
  if (program && programs.error && !programs.data) {
    return <LoadError error={programs.error} retry={() => void programs.refetch()} />
  }
  const session = programs.data?.find(({ id }) => id === program)?.sessions[place]
  const seconds = Number(asked.get('seconds'))
  const start: Start = session
    ? { on: today(), title: session.title, note: '', sets: setsOf(session.work) }
    : { on: today(), title: '', note: '', sets: [], seconds: seconds > 0 ? seconds : null }
  return (
    <WorkoutForm
      start={start}
      exercises={exercises.data}
      sending={log}
      onSend={(workout) => {
        const planned = session && program ? { assignmentId: program, session: place } : {}
        log.mutate(
          { ...workout, ...planned },
          {
            onSuccess: (logged) => {
              onLogged(logged.records)
            },
          },
        )
      }}
    />
  )
}

/** The records are the reward, so they stay until the person goes on. */
function Done({ records }: { records: BestSet[] }) {
  const { t } = useTranslation()
  const { named } = useExerciseNames()
  const { record } = useTrainingWords()
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-4">
        <h2 role="status" className="font-semibold">
          {t(records.length > 0 ? 'training.newRecords' : 'training.logged')}
        </h2>
        {records.length > 0 && (
          <ul className="grid gap-1">
            {records.map((one) => (
              <li key={`${one.exerciseId} ${one.size}`}>
                {named(one.exerciseId)}: <strong>{record(one)}</strong>
              </li>
            ))}
          </ul>
        )}
        <Button asChild>
          <Link to="/training">{t('training.toOverview')}</Link>
        </Button>
      </CardContent>
    </Card>
  )
}

export function WorkoutPage() {
  const { t } = useTranslation()
  const { id = '' } = useParams()
  const workout = useWorkout(id)
  const { exercises } = useExerciseNames()
  return (
    <TrainingPage title={workout.data?.title ?? t('training.workout')}>
      {(workout.isPending || exercises.isPending) && <Loading />}
      {workout.isError && !workout.data && (
        <LoadError error={workout.error} retry={() => void workout.refetch()} />
      )}
      {exercises.isError && !exercises.data && (
        <LoadError error={exercises.error} retry={() => void exercises.refetch()} />
      )}
      {workout.data && exercises.data && (
        <Change workout={workout.data} exercises={exercises.data} />
      )}
    </TrainingPage>
  )
}

function Change({ workout, exercises }: { workout: Workout; exercises: Exercise[] }) {
  const { t } = useTranslation()
  const { plain } = useAmounts()
  const { distance } = useTrainingWords()
  const navigate = useNavigate()
  const { agreed } = useHealthConsent()
  const change = useChangeWorkout(workout.id)
  const remove = useDeleteWorkout(workout.id)
  const measured = [
    workout.metres && distance(workout.metres),
    workout.kcal && `${plain(workout.kcal, 0)} kcal`,
    workout.averageHeartRate && t('training.heartRate', { rate: workout.averageHeartRate }),
  ].filter(Boolean)
  return (
    <>
      {workout.source !== 'MANUAL' && (
        <p className="text-sm">
          {t('training.from', { source: t(`figures.sources.${workout.source}`) })}
          {measured.length > 0 && `: ${measured.join(' · ')}`}
        </p>
      )}
      {agreed ? (
        <WorkoutForm
          start={{ ...workout, sets: workout.sets.map(typedSet) }}
          exercises={exercises}
          sending={change}
          onSend={(body) => {
            change.mutate(body)
          }}
        />
      ) : (
        <HealthConsent before="training" />
      )}
      <div className="grid justify-items-start gap-2">
        <ConfirmButton
          label={t('training.delete')}
          question={t('training.deleteQuestion')}
          disabled={remove.isPending}
          onConfirm={() => {
            remove.mutate(undefined, { onSuccess: () => void navigate('/training') })
          }}
        >
          {t('training.delete')}
        </ConfirmButton>
        <Problem error={remove.error} />
      </div>
    </>
  )
}

function WorkoutForm({
  start,
  exercises,
  sending,
  onSend,
}: {
  start: Start
  exercises: Exercise[]
  sending: { isPending: boolean; isSuccess: boolean; error: Error | null }
  onSend: (workout: NewWorkout) => void
}) {
  const { t } = useTranslation()
  const [on, setOn] = useState(start.on)
  const [title, setTitle] = useState(start.title)
  const [time, setTime] = useState(start.seconds ? formatTime(start.seconds) : '')
  const [note, setNote] = useState(start.note)
  const [sets, setSets] = useState(start.sets)
  const [checked, setChecked] = useState(false)
  const measures = new Map(exercises.map(({ id, measure }) => [id, measure]))
  const measureOf = (id: string) => measures.get(id) ?? 'REPS'
  const wrongTime = time.trim() !== '' && parseTime(time) === undefined
  const change = (index: number, texts: SetTexts) => {
    setSets(sets.map((one, i) => (i === index ? texts : one)))
  }
  return (
    <FormCard
      title={t('training.whatIDid')}
      action={t('form.save')}
      sending={sending}
      onSubmit={() => {
        setChecked(true)
        const done = sets.map((texts) => readSet(texts, measureOf(texts.exerciseId)))
        const right = done.filter((one) => one !== undefined)
        if (!isDay(on) || !title.trim() || wrongTime || right.length < done.length) return
        const seconds = parseTime(time) ?? null
        onSend({ on, title: title.trim(), seconds, note: note.trim(), sets: right })
      }}
    >
      <div className="grid gap-4 sm:grid-cols-[1fr_12rem_10rem]">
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
          max={today()}
          value={on}
          error={checked && !isDay(on) ? t('form.required') : undefined}
          onChange={(event) => {
            setOn(event.target.value)
          }}
        />
        <Field
          label={t('training.duration')}
          placeholder="45:00"
          value={time}
          error={checked && wrongTime ? t('training.wrongTime') : undefined}
          onChange={(event) => {
            setTime(event.target.value)
          }}
        />
      </div>
      <fieldset className="grid gap-4">
        <legend className="mb-2 text-sm font-medium">{t('training.setsTitle')}</legend>
        {sets.map((texts, index) => (
          <div
            // Rows have no identity of their own; every field shows what the state says.
            key={index}
            role="group"
            aria-label={t('training.setNumber', { number: index + 1 })}
            className="grid gap-3 border-t pt-4 sm:grid-cols-[1fr_auto]"
          >
            <ExerciseChoice
              label={t('training.exercise')}
              value={texts.exerciseId}
              exercises={exercises}
              onChange={(id) => {
                change(index, noSet(id))
              }}
            />
            <Button
              variant="outline"
              className="justify-self-start sm:mt-5.5"
              aria-label={t('training.removeSet', { number: index + 1 })}
              onClick={() => {
                setSets(sets.filter((_, i) => i !== index))
              }}
            >
              {t('form.remove')}
            </Button>
            <div className="grid grid-cols-2 gap-3 sm:col-span-2 sm:grid-cols-4">
              <AmountFields
                texts={texts}
                measure={measureOf(texts.exerciseId)}
                checked={checked}
                onChange={(next) => {
                  change(index, next)
                }}
              />
            </div>
          </div>
        ))}
        <Button
          variant="outline"
          className="justify-self-start"
          disabled={sets.length >= MOST_SETS}
          onClick={() => {
            // The next set is mostly the same again.
            const first = exercises.find(({ retired }) => !retired)?.id ?? ''
            setSets([...sets, sets.at(-1) ?? noSet(first)])
          }}
        >
          {t('training.addSet')}
        </Button>
      </fieldset>
      <WordsField
        label={t('training.note')}
        maxLength={2000}
        value={note}
        onChange={(event) => {
          setNote(event.target.value)
        }}
      />
    </FormCard>
  )
}
