import { useTranslation } from 'react-i18next'
import { PageHeading } from '@/components/layout/page-heading'
import { Card, CardContent } from '@/components/ui/card'
import { Keys } from '@/pages/integrations/keys'
import { Webhooks } from '@/pages/integrations/webhooks'
import { useActive } from '@/tenancy/active'

/** For administrators: programs that act for the centre, and addresses that hear what happens in it. */
export function IntegrationsPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('integrations:manage')) {
    return <PageHeading title={t('integrations.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('integrations.title')} text={t('integrations.text')} />
      <div className="grid max-w-3xl gap-6">
        <Keys />
        <Webhooks />
        <Card>
          <CardContent className="grid justify-items-start gap-3">
            <h2 className="font-semibold">{t('integrations.docs.title')}</h2>
            <p className="text-muted-foreground text-sm">{t('integrations.docs.text')}</p>
            <a className="text-sm font-medium underline underline-offset-4" href="/openapi.json">
              {t('integrations.docs.link')}
            </a>
          </CardContent>
        </Card>
      </div>
    </>
  )
}
