import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import type { BestSet } from '@/api/client'
import { useProgress, useRecords } from '@/api/training'
import { LoadError, Loading } from '@/components/load-error'
import { LineChart } from '@/components/training/line-chart'
import { TrainingPage } from '@/components/training/training-page'
import { useExerciseNames, useTrainingWords } from '@/components/training/words'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatTime } from '@/lib/clock'
import { formatDay } from '@/lib/dates'

export function RecordsPage() {
  const { t, i18n } = useTranslation()
  const records = useRecords()
  const { exercises, known, named } = useExerciseNames()
  const exerciseIds = [...new Set(records.data?.map(({ exerciseId }) => exerciseId))]
    .filter((id) => known.has(id))
    .sort((a, b) => named(a).localeCompare(named(b), i18n.language))
  return (
    <TrainingPage title={t('records.title')} text={t('records.text')}>
      {(records.isPending || exercises.isPending) && <Loading />}
      {records.isError && !records.data && (
        <LoadError error={records.error} retry={() => void records.refetch()} />
      )}
      {exercises.isError && !exercises.data && (
        <LoadError error={exercises.error} retry={() => void exercises.refetch()} />
      )}
      {records.data?.length === 0 && (
        <Card>
          <p className="text-muted-foreground p-10 text-center">{t('records.empty')}</p>
        </Card>
      )}
      {records.data && exerciseIds.length > 0 && (
        <ul className="grid gap-4 sm:grid-cols-2">
          {exerciseIds.map((id) => (
            <li key={id}>
              <Card className="h-full">
                <CardContent className="grid content-start gap-3">
                  <h2 className="font-semibold">
                    <Link
                      to={`/training/records/${id}`}
                      className="focus-visible:ring-ring/60 rounded underline underline-offset-4 outline-none focus-visible:ring-[3px]"
                    >
                      {named(id)}
                    </Link>
                  </h2>
                  <Marks of={records.data.filter(({ exerciseId }) => exerciseId === id)} />
                </CardContent>
              </Card>
            </li>
          ))}
        </ul>
      )}
    </TrainingPage>
  )
}

function Marks({ of }: { of: BestSet[] }) {
  const { region } = useAmounts()
  const { record } = useTrainingWords()
  return (
    <ul className="grid gap-1 text-sm">
      {[...of]
        .sort((a, b) => a.size - b.size)
        .map((one) => (
          <li key={one.size} className="flex justify-between gap-4">
            <strong className="tabular-nums">{record(one)}</strong>
            <span className="text-muted-foreground">
              {formatDay(one.on, region, { day: 'numeric', month: 'short', year: 'numeric' })}
            </span>
          </li>
        ))}
    </ul>
  )
}

export function ProgressPage() {
  const { t } = useTranslation()
  const { id = '' } = useParams()
  const { plain } = useAmounts()
  const progress = useProgress(id)
  const { named } = useExerciseNames()
  const { weight } = useTrainingWords()
  const measure = progress.data?.measure
  const format = (value: number) => {
    if (measure === 'WEIGHT') return weight(value)
    return measure === 'REPS' ? plain(value, 0) : formatTime(value)
  }
  return (
    <TrainingPage title={named(id)}>
      <Button asChild variant="outline" className="justify-self-start">
        <Link to="/training/records">{t('records.all')}</Link>
      </Button>
      {progress.isPending && <Loading />}
      {progress.isError && !progress.data && (
        <LoadError error={progress.error} retry={() => void progress.refetch()} />
      )}
      {progress.data && (
        <Card>
          <CardContent className="grid gap-4">
            {progress.data.items.length === 0 ? (
              <p className="text-muted-foreground p-6 text-center">{t('records.noProgress')}</p>
            ) : (
              <>
                <LineChart
                  title={t(`records.measures.${progress.data.measure}`)}
                  points={progress.data.items}
                  format={format}
                />
                <p className="text-muted-foreground text-sm">
                  {t(`records.explained.${progress.data.measure}`)}
                </p>
              </>
            )}
          </CardContent>
        </Card>
      )}
    </TrainingPage>
  )
}
