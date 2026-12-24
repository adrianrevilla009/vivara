import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { isOver, useAppointments } from '@/api/appointments'
import type { Appointment } from '@/api/client'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatHours, formatInstant, isPast } from '@/lib/times'
import { useActive } from '@/tenancy/active'

export function AppointmentsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const appointments = useAppointments()
  const all = appointments.data ?? []
  const ahead = all.filter((one) => !isOver(one) && !isPast(one.endsAt))
  const rest = all.filter((one) => !ahead.includes(one)).reverse()
  return (
    <>
      <PageHeading title={t('appointments.title')} text={t('appointments.text')} />
      <div className="grid gap-6">
        <div className="flex flex-wrap gap-3">
          <Button asChild>
            <Link to="/appointments/new">{t('appointments.book')}</Link>
          </Button>
          {may('appointments:manage') && (
            <Button asChild variant="outline">
              <Link to="/appointments/offer">{t('appointments.toOffer')}</Link>
            </Button>
          )}
        </div>
        {appointments.isPending && <Loading />}
        {appointments.isError && !appointments.data && (
          <LoadError error={appointments.error} retry={() => void appointments.refetch()} />
        )}
        {appointments.data && ahead.length === 0 && (
          <Card>
            <p className="text-muted-foreground p-10 text-center">{t('appointments.empty')}</p>
          </Card>
        )}
        {ahead.length > 0 && <List title={t('appointments.ahead')} appointments={ahead} />}
        {rest.length > 0 && <List title={t('appointments.past')} appointments={rest} />}
      </div>
    </>
  )
}

function List({ title, appointments }: { title: string; appointments: Appointment[] }) {
  const { t } = useTranslation()
  const { person } = useActive()
  return (
    <section aria-label={title} className="grid gap-3">
      <h2 className="font-semibold">{title}</h2>
      <Card>
        <ul className="divide-y">
          {appointments.map((one) => (
            <li key={one.id}>
              <Link
                to={`/appointments/${one.id}`}
                className="focus-visible:ring-ring/60 hover:bg-muted/50 grid gap-0.5 px-5 py-4 text-sm outline-none focus-visible:ring-[3px]"
              >
                <span className="text-base font-medium wrap-anywhere">
                  {t('appointments.with', { title: one.title, name: otherOf(one, person).name })}
                </span>
                <When appointment={one} />
                {one.status !== 'BOOKED' && (
                  <span className="text-muted-foreground">
                    {t(`appointments.status.${one.status}`)}
                  </span>
                )}
              </Link>
            </li>
          ))}
        </ul>
      </Card>
    </section>
  )
}

/** Whom the person meets. */
export const otherOf = ({ professional, client }: Appointment, person: string | undefined) =>
  person === professional.personId ? client : professional

/** On the clocks of the person: nobody travels to a video call. */
export function When({ appointment }: { appointment: Appointment }) {
  const { region } = useAmounts()
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone
  return (
    <span>
      {formatInstant(appointment.startsAt, here, region, { dateStyle: 'full' })},{' '}
      {formatHours(appointment.startsAt, appointment.endsAt, here, region)}
    </span>
  )
}
