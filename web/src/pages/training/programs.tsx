import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import type { Exercise, Member, NewProgram, PlannedWork, TrainingSession } from '@/api/client'
import {
  useAssignments,
  useAssignProgram,
  useEndAssignment,
  useExercises,
  useProgram,
  usePrograms,
  useRemoveProgram,
  useSaveProgram,
} from '@/api/training'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { AmountField, Choice, Field } from '@/components/nutrition/field'
import {
  AmountFields,
  ExerciseChoice,
  noSet,
  readSet,
  typedSet,
  type SetTexts,
} from '@/components/training/set-fields'
import { TrainingPage } from '@/components/training/training-page'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { WordsField } from '@/components/words-field'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, mondayOf, plusDays, today } from '@/lib/dates'
import { wholeNumber } from '@/lib/whole'
import { useActive } from '@/tenancy/active'

const MOST_SESSIONS = 200
const MOST_WORK = 30

export function ProgramsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('training:manage')) {
    return <PageHeading title={t('programs.title')} text={t('problem.forbidden')} />
  }
  return (
    <TrainingPage title={t('programs.title')} text={t('programs.text')}>
      <Button asChild className="justify-self-start">
        <Link to="/training/programs/new">{t('programs.new')}</Link>
      </Button>
      <Programs />
      {may('members:read') && <Give />}
      <Assignments />
    </TrainingPage>
  )
}

function Programs() {
  const { t } = useTranslation()
  const programs = usePrograms()
  const remove = useRemoveProgram()
  if (programs.isPending) return <Loading />
  if (!programs.data) {
    return <LoadError error={programs.error} retry={() => void programs.refetch()} />
  }
  return (
    <Card>
      {programs.data.length === 0 ? (
        <p className="text-muted-foreground p-10 text-center">{t('programs.empty')}</p>
      ) : (
        <ul className="divide-y">
          {programs.data.map(({ id, title, sessions }) => (
            <li key={id} className="flex flex-wrap items-center gap-x-4 gap-y-2 px-6 py-3">
              <Link
                to={`/training/programs/${id}`}
                className="focus-visible:ring-ring/60 rounded font-medium underline underline-offset-4 outline-none focus-visible:ring-[3px]"
              >
                {title}
              </Link>
              <span className="text-muted-foreground text-sm">
                {t('programs.sessions', { count: sessions })}
              </span>
              <div className="ml-auto">
                <ConfirmButton
                  label={t('programs.remove', { title })}
                  question={t('programs.removeQuestion', { title })}
                  disabled={remove.isPending}
                  onConfirm={() => {
                    remove.mutate(id)
                  }}
                >
                  {t('form.remove')}
                </ConfirmButton>
              </div>
            </li>
          ))}
        </ul>
      )}
      <Problem error={remove.error} />
    </Card>
  )
}

function Give() {
  const { t } = useTranslation()
  const programs = usePrograms()
  const assign = useAssignProgram()
  const [chosen, setChosen] = useState<string>()
  const [person, setPerson] = useState<Pick<Member, 'personId' | 'name' | 'email'>>()
  // Most programs begin on a Monday.
  const [startsOn, setStartsOn] = useState(plusDays(mondayOf(today()), 7))
  const [checked, setChecked] = useState(false)
  const program = chosen ?? programs.data?.[0]?.id
  if (!program) return null
  const name = person && (person.name ?? person.email)
  return (
    <FormCard
      title={t('programs.give')}
      action={t('programs.giveIt')}
      sending={assign}
      onSubmit={() => {
        setChecked(true)
        if (!person || !name || !isDay(startsOn)) return
        assign.mutate(
          { id: program, personId: person.personId, name: name.slice(0, 80), startsOn },
          {
            onSuccess: () => {
              setPerson(undefined)
              setChecked(false)
            },
          },
        )
      }}
    >
      <Choice
        label={t('programs.program')}
        value={program}
        onChange={(event) => {
          setChosen(event.target.value)
        }}
      >
        {programs.data?.map(({ id, title }) => (
          <option key={id} value={id}>
            {title}
          </option>
        ))}
      </Choice>
      <PersonPicker label={t('programs.person')} onPick={setPerson} />
      <p role="status" className="text-sm empty:hidden">
        {name && t('programs.chosen', { name })}
        {checked && !person && <span className="text-destructive">{t('form.required')}</span>}
      </p>
      <Field
        type="date"
        label={t('programs.startsOn')}
        value={startsOn}
        error={checked && !isDay(startsOn) ? t('form.required') : undefined}
        onChange={(event) => {
          setStartsOn(event.target.value)
        }}
      />
    </FormCard>
  )
}

function Assignments() {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const assignments = useAssignments()
  const end = useEndAssignment()
  if (assignments.isPending) return null
  if (!assignments.data) {
    return <LoadError error={assignments.error} retry={() => void assignments.refetch()} />
  }
  return (
    <section aria-labelledby="assignments" className="grid gap-3">
      <h2 id="assignments" className="font-semibold">
        {t('programs.given')}
      </h2>
      <Problem error={end.error} />
      <Card>
        {assignments.data.length === 0 ? (
          <p className="text-muted-foreground p-6 text-center">{t('programs.noneGiven')}</p>
        ) : (
          <ul className="divide-y">
            {assignments.data.map(({ id, title, person, startsOn, sessions, done }) => (
              <li key={id} className="flex flex-wrap items-center gap-x-4 gap-y-2 px-6 py-3">
                <div className="grid min-w-0 wrap-anywhere">
                  <span className="font-medium">{person.name}</span>
                  <span className="text-muted-foreground text-sm">
                    {title} ·{' '}
                    {formatDay(startsOn, region, {
                      day: 'numeric',
                      month: 'short',
                      year: 'numeric',
                    })}{' '}
                    · {t('training.doneOf', { done, all: sessions })}
                  </span>
                </div>
                <div className="ml-auto">
                  <ConfirmButton
                    label={t('programs.endFor', { title, name: person.name })}
                    question={t('programs.endQuestion', { title, name: person.name })}
                    disabled={end.isPending}
                    onConfirm={() => {
                      end.mutate(id)
                    }}
                  >
                    {t('training.end')}
                  </ConfirmButton>
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </section>
  )
}

export function ProgramPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const { id } = useParams()
  if (!may('training:manage')) {
    return <PageHeading title={t('programs.title')} text={t('problem.forbidden')} />
  }
  return id ? <Existing id={id} /> : <Editor title={t('programs.new')} />
}

function Existing({ id }: { id: string }) {
  const { t } = useTranslation()
  const program = useProgram(id)
  if (program.data) return <Editor title={program.data.title} id={id} program={program.data} />
  return (
    <TrainingPage title={t('programs.program')}>
      {program.isPending ? (
        <Loading />
      ) : (
        <LoadError error={program.error} retry={() => void program.refetch()} />
      )}
    </TrainingPage>
  )
}

function Editor({ title, id, program }: { title: string; id?: string; program?: NewProgram }) {
  const { t } = useTranslation()
  const exercises = useExercises()
  return (
    <TrainingPage title={title} text={t(id ? 'programs.changeText' : 'programs.newText')}>
      <Button asChild variant="outline" className="justify-self-start">
        <Link to="/training/programs">{t('programs.all')}</Link>
      </Button>
      {exercises.isPending && <Loading />}
      {exercises.isError && !exercises.data && (
        <LoadError error={exercises.error} retry={() => void exercises.refetch()} />
      )}
      {exercises.data && (
        <ProgramForm {...(id && { id })} program={program} exercises={exercises.data} />
      )}
    </TrainingPage>
  )
}

interface WorkTexts extends SetTexts {
  sets: string
}
interface SessionTexts extends Pick<TrainingSession, 'week' | 'day' | 'title' | 'note'> {
  work: WorkTexts[]
}

const typedSession = (session: TrainingSession): SessionTexts => ({
  ...session,
  work: session.work.map(({ sets, ...set }) => ({ ...typedSet(set), sets: String(sets) })),
})

const DAYS = [1, 2, 3, 4, 5, 6, 7]
const WEEKS = Array.from({ length: 52 }, (_, i) => i + 1)

function ProgramForm({
  id,
  program,
  exercises,
}: {
  id?: string
  program: NewProgram | undefined
  exercises: Exercise[]
}) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const save = useSaveProgram(id)
  const [title, setTitle] = useState(program?.title ?? '')
  const [sessions, setSessions] = useState<SessionTexts[]>(
    program?.sessions.map(typedSession) ?? [{ week: 1, day: 1, title: '', note: '', work: [] }],
  )
  const [checked, setChecked] = useState(false)
  const measures = new Map(exercises.map((exercise) => [exercise.id, exercise.measure]))
  const read = (work: WorkTexts): PlannedWork | undefined => {
    const set = readSet(work, measures.get(work.exerciseId) ?? 'REPS', true)
    const sets = wholeNumber(work.sets, 1, 50)
    return set && sets ? { ...set, sets } : undefined
  }
  const change = (index: number, part: Partial<SessionTexts>) => {
    setSessions(sessions.map((one, i) => (i === index ? { ...one, ...part } : one)))
  }
  return (
    <FormCard
      title={t('programs.program')}
      action={t('programs.save')}
      sending={save}
      onSubmit={() => {
        setChecked(true)
        const all = sessions.map((session) => {
          const work = session.work.map(read).filter((one) => one !== undefined)
          const right = work.length === session.work.length && session.title.trim()
          const { week, day, note } = session
          return right
            ? { week, day, title: session.title.trim(), note: note.trim(), work }
            : undefined
        })
        const right = all.filter((one) => one !== undefined)
        if (!title.trim() || right.length < all.length) return
        save.mutate(
          { title: title.trim(), sessions: right },
          { onSuccess: () => void navigate('/training/programs') },
        )
      }}
    >
      <Field
        label={t('training.name')}
        maxLength={80}
        value={title}
        error={checked && !title.trim() ? t('form.required') : undefined}
        onChange={(event) => {
          setTitle(event.target.value)
        }}
      />
      {sessions.map((session, index) => (
        <SessionFields
          // Rows have no identity of their own; every field shows what the state says.
          key={index}
          number={index + 1}
          session={session}
          exercises={exercises}
          measures={measures}
          checked={checked}
          onChange={(part) => {
            change(index, part)
          }}
          onRemove={
            sessions.length > 1
              ? () => {
                  setSessions(sessions.filter((_, i) => i !== index))
                }
              : undefined
          }
        />
      ))}
      <Button
        variant="outline"
        className="justify-self-start"
        disabled={sessions.length >= MOST_SESSIONS}
        onClick={() => {
          // Weeks look alike, so the next session starts as a copy of the last.
          const last = sessions.at(-1)
          const { week = 1, day = 0 } = last ?? {}
          const next =
            day + 2 > 7 ? { week: Math.min(week + 1, 52), day: 1 } : { week, day: day + 2 }
          setSessions([...sessions, { title: '', note: '', work: [], ...last, ...next }])
        }}
      >
        {t('programs.addSession')}
      </Button>
    </FormCard>
  )
}

function SessionFields({
  number,
  session,
  exercises,
  measures,
  checked,
  onChange,
  onRemove,
}: {
  number: number
  session: SessionTexts
  exercises: Exercise[]
  measures: Map<string, Exercise['measure']>
  checked: boolean
  onChange: (part: Partial<SessionTexts>) => void
  onRemove: (() => void) | undefined
}) {
  const { t } = useTranslation()
  const changeWork = (index: number, part: Partial<WorkTexts>) => {
    onChange({ work: session.work.map((one, i) => (i === index ? { ...one, ...part } : one)) })
  }
  return (
    <fieldset className="grid gap-4 rounded-xl border p-4">
      <legend className="px-2 text-sm font-medium">{t('programs.session', { number })}</legend>
      <div className="grid gap-4 sm:grid-cols-[1fr_8rem_8rem]">
        <Field
          label={t('programs.sessionName')}
          maxLength={80}
          value={session.title}
          error={checked && !session.title.trim() ? t('form.required') : undefined}
          onChange={(event) => {
            onChange({ title: event.target.value })
          }}
        />
        <Choice
          label={t('programs.week')}
          value={session.week}
          onChange={(event) => {
            onChange({ week: Number(event.target.value) })
          }}
        >
          {WEEKS.map((week) => (
            <option key={week}>{week}</option>
          ))}
        </Choice>
        <Choice
          label={t('programs.day')}
          value={session.day}
          onChange={(event) => {
            onChange({ day: Number(event.target.value) })
          }}
        >
          {DAYS.map((day) => (
            <option key={day}>{day}</option>
          ))}
        </Choice>
      </div>
      {session.work.map((work, index) => (
        <div
          key={index}
          role="group"
          aria-label={t('programs.exerciseNumber', { number: index + 1 })}
          className="grid gap-3 border-t pt-4 sm:grid-cols-[1fr_auto]"
        >
          <ExerciseChoice
            label={t('training.exercise')}
            value={work.exerciseId}
            exercises={exercises}
            onChange={(exerciseId) => {
              changeWork(index, noSet(exerciseId))
            }}
          />
          <Button
            variant="outline"
            className="justify-self-start sm:mt-5.5"
            aria-label={t('programs.removeExercise', { number: index + 1 })}
            onClick={() => {
              onChange({ work: session.work.filter((_, i) => i !== index) })
            }}
          >
            {t('form.remove')}
          </Button>
          <div className="grid grid-cols-2 gap-3 sm:col-span-2 sm:grid-cols-5">
            <AmountField
              label={t('programs.sets')}
              value={work.sets}
              error={checked && !wholeNumber(work.sets, 1, 50) ? t('form.number') : undefined}
              onChange={(event) => {
                changeWork(index, { sets: event.target.value })
              }}
            />
            <AmountFields
              plan
              texts={work}
              measure={measures.get(work.exerciseId) ?? 'REPS'}
              checked={checked}
              onChange={(texts) => {
                changeWork(index, texts)
              }}
            />
          </div>
        </div>
      ))}
      <Button
        variant="outline"
        className="justify-self-start"
        aria-label={t('programs.addExerciseTo', { number })}
        disabled={session.work.length >= MOST_WORK}
        onClick={() => {
          const first = exercises.find(({ retired }) => !retired)?.id ?? ''
          onChange({ work: [...session.work, { ...noSet(first), sets: '3' }] })
        }}
      >
        {t('programs.addExercise')}
      </Button>
      <WordsField
        label={t('training.note')}
        maxLength={2000}
        value={session.note}
        onChange={(event) => {
          onChange({ note: event.target.value })
        }}
      />
      {onRemove && (
        <Button
          variant="outline"
          className="justify-self-start"
          aria-label={t('programs.removeSession', { number })}
          onClick={onRemove}
        >
          {t('programs.removeIt')}
        </Button>
      )}
    </fieldset>
  )
}
