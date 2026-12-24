import { lazy, Suspense, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { isOver, useEndSession, useOpenSession, useTicket } from '@/api/appointments'
import type { Appointment } from '@/api/client'
import { Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatInstant, isPast } from '@/lib/times'

/** Only people in a session pay for the size of the video client. */
const VideoRoom = lazy(() => import('./video-room'))

/** From the waiting room into the video call and out again. */
export function Session({
  appointment,
  professional,
}: {
  appointment: Appointment
  professional: boolean
}) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const { id, status, opensAt, endsAt } = appointment
  // Every visit has its own ticket: an old one opens nothing.
  const [{ inside, visit }, setPlace] = useState({ inside: false, visit: 0 })
  const open = useOpenSession(id)
  const end = useEndSession(id)
  const ticket = useTicket(id, visit, inside)

  if (isOver(appointment) || (status === 'BOOKED' && isPast(endsAt))) return null
  if (!isPast(opensAt)) {
    const here = Intl.DateTimeFormat().resolvedOptions().timeZone
    return (
      <p className="text-muted-foreground text-sm">
        {t('session.opensAt', {
          time: formatInstant(opensAt, here, region, { hour: 'numeric', minute: '2-digit' }),
        })}
      </p>
    )
  }
  const leave = () => {
    setPlace({ inside: false, visit })
  }
  const goIn = () => {
    setPlace({ inside: true, visit: visit + 1 })
  }
  const enter = () => {
    if (!professional) goIn()
    // Also when it is open already: after a restart the video server has forgotten the room.
    else open.mutate(undefined, { onSuccess: goIn })
  }
  return (
    <Card>
      <CardContent className="grid gap-4">
        <h2 className="font-semibold">{t('session.title')}</h2>
        {!inside && (
          <>
            {status === 'BOOKED' && (
              <p className="text-sm">
                {t(professional ? 'session.forProfessional' : 'session.forClient')}
              </p>
            )}
            <Button className="justify-self-start" disabled={open.isPending} onClick={enter}>
              {t(professional && status === 'BOOKED' ? 'session.open' : 'session.join')}
            </Button>
          </>
        )}
        {inside && ticket.data && !ticket.data.ticket && (
          <p role="status">{t('session.waiting', { name: appointment.professional.name })}</p>
        )}
        {inside && ticket.data?.ticket && (
          <Suspense fallback={<Loading />}>
            <VideoRoom ticket={ticket.data.ticket} onLeave={leave} />
          </Suspense>
        )}
        {inside && !ticket.data?.ticket && (
          <Button variant="outline" className="justify-self-start" onClick={leave}>
            {t('session.leave')}
          </Button>
        )}
        {professional && status === 'OPEN' && (
          <Button
            variant="outline"
            className="justify-self-start"
            disabled={end.isPending}
            onClick={() => {
              end.mutate(undefined, { onSuccess: leave })
            }}
          >
            {t('session.end')}
          </Button>
        )}
        <Problem error={ticket.error ?? open.error ?? end.error} />
      </CardContent>
    </Card>
  )
}
