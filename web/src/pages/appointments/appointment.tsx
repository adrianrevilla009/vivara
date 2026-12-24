import { useTranslation } from 'react-i18next'
import { useParams } from 'react-router'
import { isOver, useAppointment, useCancelAppointment } from '@/api/appointments'
import type { Appointment } from '@/api/client'
import { Answers, Note, SharedSummary, WriteSummary } from '@/components/appointments/notes'
import { Session } from '@/components/appointments/session'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { isPast } from '@/lib/times'
import { otherOf, When } from '@/pages/appointments/appointments'
import { useActive } from '@/tenancy/active'

export function AppointmentPage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  const appointment = useAppointment(id)
  if (appointment.isPending) return <Loading />
  if (!appointment.data) {
    return (
      <>
        <PageHeading title={t('appointments.title')} text="" />
        <LoadError error={appointment.error} retry={() => void appointment.refetch()} />
      </>
    )
  }
  return <Details appointment={appointment.data} />
}

function Details({ appointment }: { appointment: Appointment }) {
  const { t } = useTranslation()
  const { person } = useActive()
  const mine = person === appointment.professional.personId
  const cancel = useCancelAppointment(appointment.id)
  const { name } = otherOf(appointment, person)
  return (
    <>
      <PageHeading
        title={t('appointments.with', { title: appointment.title, name })}
        text={t(`appointments.status.${appointment.status}`)}
      />
      <div className="grid max-w-3xl gap-6">
        <p>
          <When appointment={appointment} />
        </p>
        <Session appointment={appointment} professional={mine} />
        {appointment.questions > 0 && (
          <Answers appointment={appointment} readOnly={mine || isOver(appointment)} />
        )}
        {mine && appointment.status !== 'CANCELLED' && (
          <>
            <Note id={appointment.id} />
            <WriteSummary id={appointment.id} />
          </>
        )}
        {!mine && <SharedSummary id={appointment.id} />}
        {appointment.status === 'BOOKED' && !isPast(appointment.endsAt) && (
          <div className="grid justify-items-start gap-2">
            <ConfirmButton
              label={t('appointments.cancel')}
              question={t('appointments.cancelQuestion', { name })}
              disabled={cancel.isPending}
              onConfirm={() => {
                cancel.mutate()
              }}
            >
              {t('appointments.cancel')}
            </ConfirmButton>
            <Problem error={cancel.error} />
          </div>
        )}
      </div>
    </>
  )
}
