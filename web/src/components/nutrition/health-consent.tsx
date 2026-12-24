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
  const { consent, agreed } = useHealthConsent()
  const day = useDay(date, agreed)
  // Without a connection only the kept day knows, and none is kept without the consent.
  return { day, canLog: (agreed || !consent) && day.data?.canLog === true }
}

const WORDS = {
  diary: { title: 'healthData.title', text: 'healthData.private', agree: 'healthData.agree' },
  session: { title: 'session.consent', text: 'session.consentText', agree: 'session.agree' },
  training: { title: 'training.consent', text: 'training.consentText', agree: 'healthData.agree' },
} as const

/** Stands where something would be written that needs the consent for health data. */
export function HealthConsent({ before = 'diary' }: { before?: keyof typeof WORDS }) {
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
        <h2 className="font-semibold">{t(WORDS[before].title)}</h2>
        <p className="text-sm">{t('consents.HEALTH_DATA.text')}</p>
        <p className="text-muted-foreground text-sm">{t(WORDS[before].text)}</p>
        <Button
          disabled={!consent || decide.isPending}
          onClick={() => {
            if (consent) decide.mutate([{ consent, granted: true }])
          }}
        >
          {t(WORDS[before].agree)}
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
