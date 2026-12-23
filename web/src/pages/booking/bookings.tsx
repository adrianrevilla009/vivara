import { IconCalendarDown } from '@tabler/icons-react'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { useCalendarFile, useMyBookings } from '@/api/booking'
import type { GymClass } from '@/api/client'
import { ClassCard, holds, isUpcoming } from '@/components/booking/class-card'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatInstant } from '@/lib/times'

function save(file: Blob, name: string) {
  const url = URL.createObjectURL(file)
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.click()
  URL.revokeObjectURL(url)
}

export function BookingsPage() {
  const { t } = useTranslation()
  const bookings = useMyBookings()
  const calendar = useCalendarFile()
  const all = [...(bookings.data ?? [])].sort((a, b) => a.startsAt.localeCompare(b.startsAt))
  const ahead = all.filter((one) => isUpcoming(one) && holds(one))
  const rest = all.filter((one) => !ahead.includes(one)).reverse()
  return (
    <>
      <PageHeading title={t('bookings.title')} text={t('bookings.text')} />
      {bookings.isPending && <Loading />}
      {bookings.isError && !bookings.data && (
        <LoadError error={bookings.error} retry={() => void bookings.refetch()} />
      )}
      {bookings.data && (
        <div className="grid gap-6">
          {ahead.length > 0 ? (
            <Classes title={t('bookings.ahead')} classes={ahead} />
          ) : (
            <Card>
              <div className="grid justify-items-center gap-4 p-10 text-center">
                <p className="text-muted-foreground">{t('bookings.empty')}</p>
                <Button asChild>
                  <Link to="/timetable">{t('bookings.toTimetable')}</Link>
                </Button>
              </div>
            </Card>
          )}
          {ahead.length > 0 && (
            <div className="grid justify-items-start gap-2">
              <Button
                variant="outline"
                disabled={calendar.isPending}
                onClick={() => {
                  calendar.mutate(undefined, {
                    onSuccess: (file) => {
                      save(file, 'vivara.ics')
                    },
                  })
                }}
              >
                <IconCalendarDown aria-hidden />
                {t('bookings.calendar')}
              </Button>
              <Problem error={calendar.error} />
            </div>
          )}
          {rest.length > 0 && <Classes title={t('bookings.past')} classes={rest} />}
        </div>
      )}
    </>
  )
}

function Classes({ title, classes }: { title: string; classes: GymClass[] }) {
  const { region } = useAmounts()
  return (
    <section aria-label={title} className="grid gap-3">
      <h2 className="font-semibold">{title}</h2>
      <Card>
        <ul className="divide-y">
          {classes.map((gymClass) => (
            <ClassCard
              key={gymClass.id}
              gymClass={gymClass}
              day={`${formatInstant(gymClass.startsAt, gymClass.timeZone, region, {
                weekday: 'short',
                day: 'numeric',
                month: 'short',
              })}, `}
            />
          ))}
        </ul>
      </Card>
    </section>
  )
}
