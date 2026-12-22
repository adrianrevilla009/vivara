import { useEffect, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { useAcceptInvitation } from '@/api/tenant'
import { messageOf } from '@/api/problem'
import { PageHeading } from '@/components/layout/page-heading'
import { Button } from '@/components/ui/button'
import { useSwitchTenant } from '@/tenancy/active'

/** Where the link of an invitation leads: `/join#<token>`. */
export function JoinPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [token] = useState(() => window.location.hash.slice(1))
  const accept = useAcceptInvitation()
  const enter = useSwitchTenant()
  const error = accept.error ?? enter.error

  // The secret leaves the address bar and the history.
  useEffect(() => {
    if (window.location.hash) void navigate({ hash: '' }, { replace: true })
  }, [navigate])

  if (!token) return <PageHeading title={t('join.title')} text={t('join.noToken')} />

  const join = async () => {
    try {
      const { tenantId } = accept.data ?? (await accept.mutateAsync(token))
      await enter.mutateAsync(tenantId)
      await navigate('/', { replace: true })
    } catch {
      // `error` shows it.
    }
  }
  return (
    <>
      <PageHeading title={t('join.title')} text={t('join.text')} />
      {error && (
        <p role="alert" className="text-destructive mb-4 max-w-prose">
          {t(messageOf(error))}
        </p>
      )}
      <Button size="lg" disabled={accept.isPending || enter.isPending} onClick={() => void join()}>
        {t('join.action')}
      </Button>
    </>
  )
}
