import { IconChevronLeft, IconChevronRight } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import { Button } from '@/components/ui/button'
import { useAmounts } from '@/lib/amounts'
import { isDay, mondayOf, plusDays, today } from '@/lib/dates'

/** The week that the address names, or this one: Monday and Sunday. */
export function useWeek() {
  const { date } = useParams()
  const from = mondayOf(isDay(date) ? date : today())
  return { from, to: plusDays(from, 6) }
}

export function WeekPicker({ at, from, to }: { at: string; from: string; to: string }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const range = new Intl.DateTimeFormat(region, { dateStyle: 'medium', timeZone: 'UTC' })
  const step = (days: number, label: string, icon: typeof IconChevronLeft) => {
    const Icon = icon
    return (
      <Button asChild variant="outline" size="icon">
        <Link to={`${at}/${plusDays(from, days)}`} aria-label={label}>
          <Icon aria-hidden />
        </Link>
      </Button>
    )
  }
  return (
    <div className="flex flex-wrap items-center gap-3">
      {step(-7, t('week.previous'), IconChevronLeft)}
      <h2 aria-live="polite" className="font-semibold">
        {range.formatRange(new Date(`${from}T00:00:00Z`), new Date(`${to}T00:00:00Z`))}
      </h2>
      {step(7, t('week.next'), IconChevronRight)}
      {from !== mondayOf(today()) && (
        <Button asChild variant="ghost">
          <Link to={at}>{t('week.this')}</Link>
        </Button>
      )}
    </div>
  )
}
