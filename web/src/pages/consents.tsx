import { useTranslation } from 'react-i18next'
import { useDecide, useMe } from '@/api/identity'
import { messageOf } from '@/api/problem'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Card, CardContent } from '@/components/ui/card'
import { ConsentText } from '@/tenancy/consent-text'

/** What the person agreed to; optional consents can be taken back as easily as they were given. */
export function ConsentsPage() {
  const { t } = useTranslation()
  const me = useMe()
  const decide = useDecide()
  return (
    <>
      <PageHeading title={t('consents.title')} text={t('consents.text')} />
      {me.isPending && <Loading />}
      {me.isError && <LoadError error={me.error} retry={() => void me.refetch()} />}
      {me.data && (
        <Card className="max-w-xl">
          <CardContent className="grid gap-5">
            {me.data.consents.map((consent) => (
              <ConsentText
                key={consent.purpose}
                consent={consent}
                checked={consent.inForce}
                disabled={consent.required || decide.isPending}
                onChange={(granted) => {
                  decide.mutate([{ consent, granted }])
                }}
              />
            ))}
            <p aria-live="polite" className="min-h-5 text-sm">
              {decide.isSuccess && t('consents.saved')}
              {decide.error && (
                <span className="text-destructive">{t(messageOf(decide.error))}</span>
              )}
            </p>
          </CardContent>
        </Card>
      )}
    </>
  )
}
