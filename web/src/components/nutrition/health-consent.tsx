import { useTranslation } from 'react-i18next'
import { useDecide, useMe } from '@/api/identity'
import { useDay } from '@/api/nutrition'
import { messageOf } from '@/api/problem'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

/** Whether the person has agreed; the diary itself hears of it a moment later. */
export function useHealthConsent() {
  const me = useMe()
  const consent = me.data?.consents.find(({ purpose }) => purpose === 'HEALTH_DATA')
  return { consent, agreed: consent?.inForce ?? false }
}

/** A day of the diary, which takes entries only while the person agrees and the diary knows it. */
export function useMyDay(date: string) {
  const { agreed } = useHealthConsent()
  const day = useDay(date, agreed)
  return { day, canLog: agreed && day.data?.canLog === true }
}

/** Stands where something would be written that needs the consent for health data. */
export function HealthConsent({
  session = false,
}: {
  /** Before a session, not in the diary. */ session?: boolean
}) {
  const { t } = useTranslation()
  const { consent, agreed } = useHealthConsent()
  const decide = useDecide()
  if (agreed) {
    return (
      <p role="status" className="text-muted-foreground p-4 text-sm">
        {t('healthData.waiting')}
      </p>
    )
  }
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t(session ? 'session.consent' : 'healthData.title')}</h2>
        <p className="text-sm">{t('consents.HEALTH_DATA.text')}</p>
        <p className="text-muted-foreground text-sm">
          {t(session ? 'session.consentText' : 'healthData.private')}
        </p>
        <Button
          disabled={!consent || decide.isPending}
          onClick={() => {
            if (consent) decide.mutate([{ consent, granted: true }])
          }}
        >
          {t(session ? 'session.agree' : 'healthData.agree')}
        </Button>
        {decide.error && (
          <p role="alert" className="text-destructive text-sm">
            {t(messageOf(decide.error))}
          </p>
        )}
      </CardContent>
    </Card>
  )
}
