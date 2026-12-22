import { useTranslation } from 'react-i18next'
import { messageOf } from '@/api/problem'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'

export function LoadError({ error, retry }: { error: Error; retry: () => void }) {
  const { t } = useTranslation()
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-4">
        <p role="alert">{t(messageOf(error))}</p>
        <Button variant="outline" onClick={retry}>
          {t('common.retry')}
        </Button>
      </CardContent>
    </Card>
  )
}

/** What went wrong, next to what is still there. */
export function Problem({ error }: { error: Error | null }) {
  const { t } = useTranslation()
  if (!error) return null
  return (
    <p role="alert" className="text-destructive text-sm">
      {t(messageOf(error))}
    </p>
  )
}

export function Loading() {
  const { t } = useTranslation()
  return (
    <p role="status" className="text-muted-foreground p-4 text-sm">
      {t('common.loading')}
    </p>
  )
}
