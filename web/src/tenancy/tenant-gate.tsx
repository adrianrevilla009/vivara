import { useEffect, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { Outlet } from 'react-router'
import { useIntroduction } from '@/api/notification'
import { useChatNews } from '@/api/chat-news'
import { messageOf } from '@/api/problem'
import { useMyTenants } from '@/api/tenant'
import { LoadError, Loading } from '@/components/load-error'
import { PageHeading } from '@/components/layout/page-heading'
import { Button } from '@/components/ui/button'
import { useSendWaiting } from '@/offline/use-offline'
import { useActive, useSwitchTenant } from './active'

/** Pages about a tenant need an active one: the only one is chosen, among several the person chooses. */
export function TenantGate() {
  const { tenantId } = useActive()
  useIntroduction(tenantId)
  useChatNews(tenantId)
  useSendWaiting()
  // The key drops half-filled forms of the last tenant.
  return tenantId ? <Outlet key={tenantId} /> : <ChooseTenant />
}

function ChooseTenant() {
  const { t } = useTranslation()
  const tenants = useMyTenants()
  const { mutate, isPending, isSuccess, error } = useSwitchTenant()
  const only = tenants.data?.length === 1 ? tenants.data[0]?.id : undefined
  const started = useRef(false)

  useEffect(() => {
    if (!only || started.current) return
    started.current = true
    mutate(only)
  }, [only, mutate])

  if (tenants.isError)
    return <LoadError error={tenants.error} retry={() => void tenants.refetch()} />
  if (error && only) {
    return (
      <LoadError
        error={error}
        retry={() => {
          mutate(only)
        }}
      />
    )
  }
  if (tenants.isPending || only || isPending || isSuccess) return <Loading />
  if (tenants.data.length === 0) {
    return <PageHeading title={t('tenants.none')} text={t('tenants.noneText')} />
  }
  return (
    <>
      <PageHeading title={t('tenants.choose')} />
      {error && (
        <p role="alert" className="text-destructive mb-4">
          {t(messageOf(error))}
        </p>
      )}
      <ul className="grid max-w-md gap-3">
        {tenants.data.map(({ id, name, role }) => (
          <li key={id}>
            <Button
              variant="outline"
              className="h-auto w-full justify-between rounded-xl px-5 py-4 whitespace-normal"
              onClick={() => {
                mutate(id)
              }}
            >
              {name}
              <span className="text-muted-foreground font-normal">{t(`role.${role}`)}</span>
            </Button>
          </li>
        ))}
      </ul>
    </>
  )
}
