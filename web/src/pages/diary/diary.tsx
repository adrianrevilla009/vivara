import { IconChevronLeft, IconChevronRight, IconPlus } from '@tabler/icons-react'
import { useState, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useParams } from 'react-router'
import type { Day, Meal } from '@/api/client'
import { useRepeatMeal } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { HealthConsent, useMyDay } from '@/components/nutrition/health-consent'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { useAmounts } from '@/lib/amounts'
import { formatDay, isDay, plusDays, today } from '@/lib/dates'
import { KeepHere, OfflineStatus, RefusedChanges } from '@/offline/offline-card'
import { DaySummary } from './day-summary'
import { EntryRow } from './entry-row'
import { MEALS } from './meals'

export function DiaryPage() {
  const params = useParams()
  const { t } = useTranslation()
  const { region } = useAmounts()
  const date = isDay(params.date) ? params.date : today()
  const { day, canLog } = useMyDay(date)
  return (
    <>
      <PageHeading title={t('diary.title')} text={formatDay(date, region)} />
      <OfflineStatus />
      <RefusedChanges />
      <DayPicker date={date} />
      {day.isPending && <Loading />}
      {day.isError && !day.data && <LoadError error={day.error} retry={() => void day.refetch()} />}
      {day.data && (
        <div className="grid gap-4">
          {!canLog && <HealthConsent />}
          <DaySummary day={day.data} />
          <div className="grid gap-4 lg:grid-cols-2">
            {MEALS.map((meal) => (
              <MealCard key={`${date} ${meal}`} day={{ ...day.data, canLog }} meal={meal} />
            ))}
          </div>
          {canLog && <KeepHere />}
        </div>
      )}
    </>
  )
}

function DayPicker({ date }: { date: string }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  // While somebody types a year, the field holds years such as 0002; they must stay to be completed.
  const [typed, setTyped] = useState({ date, text: date })
  const step = (days: number, label: string, icon: ReactNode) => (
    <Button asChild variant="outline" size="icon">
      <Link to={`/diary/${plusDays(date, days)}`} aria-label={label}>
        {icon}
      </Link>
    </Button>
  )
  return (
    <div className="mb-4 flex flex-wrap items-center gap-2">
      {step(-1, t('diary.previous'), <IconChevronLeft aria-hidden />)}
      <Input
        type="date"
        aria-label={t('diary.date')}
        className="w-auto"
        value={typed.date === date ? typed.text : date}
        onChange={(event) => {
          setTyped({ date, text: event.target.value })
          if (isDay(event.target.value)) void navigate(`/diary/${event.target.value}`)
        }}
      />
      {step(1, t('diary.next'), <IconChevronRight aria-hidden />)}
      {date !== today() && (
        <Button asChild variant="ghost">
          <Link to="/diary">{t('diary.today')}</Link>
        </Button>
      )}
    </div>
  )
}

function MealCard({ day, meal }: { day: Day; meal: Meal }) {
  const { t } = useTranslation()
  const { nutrient } = useAmounts()
  const repeat = useRepeatMeal(day.date)
  const entries = day.entries.filter((entry) => entry.meal === meal)
  const name = t(`meal.${meal}`)
  const energy = entries.reduce((sum, { nutrients }) => sum + (nutrients.energyKcal ?? 0), 0)
  return (
    <Card>
      <CardContent className="grid content-start gap-3">
        <div className="flex items-center gap-3">
          <h2 className="font-semibold">{name}</h2>
          {entries.length > 0 && (
            <span className="text-muted-foreground text-sm tabular-nums">
              {nutrient('energyKcal', energy)}
            </span>
          )}
          {day.canLog && (
            <Button asChild variant="outline" className="ml-auto">
              <Link
                to={`/diary/${day.date}/add?meal=${meal}`}
                aria-label={t('diary.addTo', { meal: name })}
              >
                <IconPlus aria-hidden />
                {t('diary.add')}
              </Link>
            </Button>
          )}
        </div>
        {entries.length === 0 ? (
          <p className="text-muted-foreground text-sm">{t('diary.empty')}</p>
        ) : (
          <ul className="divide-y">
            {entries.map((entry) => (
              <EntryRow key={entry.id} entry={entry} canChange={day.canLog} />
            ))}
          </ul>
        )}
        {entries.length === 0 && day.canLog && (
          <Button
            variant="ghost"
            className="-ml-3 justify-self-start"
            aria-label={t('diary.repeatMeal', { meal: name })}
            disabled={repeat.isPending}
            onClick={() => {
              repeat.mutate({ from: plusDays(day.date, -1), meal })
            }}
          >
            {t('diary.repeat')}
          </Button>
        )}
        <p aria-live="polite" className="text-sm empty:hidden">
          {repeat.data === 0 && t('diary.nothingBefore')}
          {repeat.error && t(messageOf(repeat.error))}
        </p>
      </CardContent>
    </Card>
  )
}
