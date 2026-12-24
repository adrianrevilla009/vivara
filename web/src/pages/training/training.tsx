import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import type { MyProgram } from '@/api/client'
import { useEndAssignment, useMyPrograms, useStreak, useWorkouts } from '@/api/training'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { TrainingPage } from '@/components/training/training-page'
import { useExerciseNames, useTrainingWords } from '@/components/training/words'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatTime } from '@/lib/clock'
import { formatDay, plusDays, today } from '@/lib/dates'

/** What is planned, what was done, and how regular it is. */
export function TrainingOverviewPage() {
  const { t } = useTranslation()
  return (
    <TrainingPage title={t('training.title')} text={t('training.text')}>
      <Streak />
      <MyPrograms />
      <Latest />
    </TrainingPage>
  )
}

function Streak() {
  const { t } = useTranslation()
  const streak = useStreak(today())
  return (
    <Card>
      <CardContent className="flex flex-wrap items-center gap-x-10 gap-y-4">
        {streak.data && (
          <dl className="flex gap-10">
            <div>
              <dt className="text-muted-foreground text-sm">{t('training.streak')}</dt>
              <dd className="text-2xl font-bold tracking-tight">
                {t('training.weeks', { count: streak.data.weeks })}
              </dd>
            </div>
            <div>
              <dt className="text-muted-foreground text-sm">{t('training.thisWeek')}</dt>
              <dd className="text-2xl font-bold tracking-tight">
                {t('training.days', { count: streak.data.thisWeek })}
              </dd>
            </div>
          </dl>
        )}
        <div className="flex flex-wrap gap-3 sm:ml-auto">
          <Button asChild>
            <Link to="/training/log">{t('training.log')}</Link>
          </Button>
          <Button asChild variant="outline">
            <Link to="/calendar">{t('training.toCalendar')}</Link>
          </Button>
        </div>
      </CardContent>
    </Card>
  )
}

function MyPrograms() {
  const programs = useMyPrograms()
  if (programs.isError && !programs.data) {
    return <LoadError error={programs.error} retry={() => void programs.refetch()} />
  }
  return programs.data?.map((program) => <MyProgramCard key={program.id} program={program} />)
}

function MyProgramCard({ program }: { program: MyProgram }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { set } = useTrainingWords()
  const { named } = useExerciseNames()
  const end = useEndAssignment()
  const done = program.sessions.filter((session) => session.done).length
  const all = program.sessions.map((session, place) => ({ ...session, place }))
  const open = all.filter((session) => !session.done)
  return (
    <Card>
      <CardContent className="grid gap-4">
        <div className="flex flex-wrap items-start gap-3">
          <div>
            <h2 className="font-semibold">{program.title}</h2>
            <p className="text-muted-foreground text-sm">
              {t('training.doneOf', { done, all: all.length })}
            </p>
          </div>
          <div className="ml-auto">
            <ConfirmButton
              label={t('training.endProgram', { title: program.title })}
              question={t('training.endQuestion', { title: program.title })}
              disabled={end.isPending}
              onConfirm={() => {
                end.mutate(program.id)
              }}
            >
              {t('training.end')}
            </ConfirmButton>
          </div>
        </div>
        <Problem error={end.error} />
        {open.length === 0 && <p className="text-sm">{t('training.allDone')}</p>}
        <ol className="divide-y">
          {open.slice(0, 3).map((session) => (
            <li key={session.place} className="grid gap-2 py-3 first:pt-0 last:pb-0">
              <div className="flex flex-wrap items-center gap-3">
                <h3 className="font-medium">
                  {session.title}{' '}
                  <span className="text-muted-foreground font-normal">
                    {formatDay(session.on, region)}
                  </span>
                </h3>
                <Button asChild variant="outline" className="ml-auto">
                  <Link
                    to={`/training/log?program=${program.id}&session=${session.place}`}
                    aria-label={t('training.logSession', { title: session.title })}
                  >
                    {t('training.logIt')}
                  </Link>
                </Button>
              </div>
              {session.note && <p className="text-sm whitespace-pre-line">{session.note}</p>}
              <ul className="text-sm">
                {session.work.map(({ sets, exerciseId, ...amounts }, index) => (
                  <li key={index}>
                    {named(exerciseId)}:{' '}
                    {[t('training.sets', { count: sets }), set(amounts)]
                      .filter(Boolean)
                      .join(' · ')}
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ol>
      </CardContent>
    </Card>
  )
}

const WEEKS = 8

function Latest() {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { distance } = useTrainingWords()
  const workouts = useWorkouts(plusDays(today(), -7 * WEEKS), plusDays(today(), 1))
  if (workouts.isPending) return <Loading />
  if (!workouts.data) {
    return <LoadError error={workouts.error} retry={() => void workouts.refetch()} />
  }
  return (
    <section aria-labelledby="latest" className="grid gap-3">
      <h2 id="latest" className="font-semibold">
        {t('training.latest')}
      </h2>
      <Card>
        {workouts.data.length === 0 ? (
          <p className="text-muted-foreground p-10 text-center">{t('training.empty')}</p>
        ) : (
          <ul className="divide-y">
            {workouts.data.map((workout) => (
              <li
                key={workout.id}
                className="flex flex-wrap items-center gap-x-4 gap-y-1 px-6 py-4"
              >
                <Link
                  to={`/training/workouts/${workout.id}`}
                  className="focus-visible:ring-ring/60 rounded font-medium underline-offset-4 outline-none hover:underline focus-visible:ring-[3px]"
                >
                  {workout.title}
                </Link>
                <span className="text-muted-foreground text-sm">
                  {formatDay(workout.on, region)}
                </span>
                <span className="text-muted-foreground ml-auto text-sm tabular-nums">
                  {[
                    workout.sets.length > 0 && t('training.sets', { count: workout.sets.length }),
                    workout.metres && distance(workout.metres),
                    workout.seconds && formatTime(workout.seconds),
                  ]
                    .filter(Boolean)
                    .join(' · ')}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </section>
  )
}
