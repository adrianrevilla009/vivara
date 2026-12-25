import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { ConfirmButton } from '@/components/confirm-button'
import { Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDay } from '@/lib/dates'
import { waitingOf, type Change } from './changes'
import { useKept, useNoConnection } from './device'
import { discard, tryAgain } from './diary'
import { forgetHere, useKeep } from './use-offline'

const canKeep = () => 'serviceWorker' in navigator && 'indexedDB' in window && 'locks' in navigator

/** Whether there is a connection, and what waits for one. */
export function OfflineStatus() {
  const { t } = useTranslation()
  const waiting = waitingOf(useKept()).length
  const isLost = useNoConnection()
  return (
    <p role="status" className="bg-muted mb-4 rounded-lg px-4 py-3 text-sm empty:hidden">
      {[isLost && t('offline.lost'), waiting > 0 && t('offline.waiting', { count: waiting })]
        .filter(Boolean)
        .join(' ')}
    </p>
  )
}

/** Changes that the service does not want: the person decides. */
export function RefusedChanges() {
  const { t } = useTranslation()
  const refused = useKept()?.changes.filter((change) => change.refused) ?? []
  if (refused.length === 0) return null
  return (
    <Card role="region" aria-label={t('offline.refused')} className="mb-4">
      <CardContent className="grid gap-3">
        <h2 className="font-semibold">{t('offline.refused')}</h2>
        <p className="text-sm">{t('offline.refusedText')}</p>
        <ul className="divide-y">
          {refused.map((change) => (
            <Refused key={change.key} change={change} />
          ))}
        </ul>
      </CardContent>
    </Card>
  )
}

function Refused({ change }: { change: Change }) {
  const { t } = useTranslation()
  const { region, plain } = useAmounts()
  const entries = change.kind === 'copy' ? change.entries : [change.entry]
  const names = entries.map(({ name }) => name ?? t('diary.quick')).join(', ')
  const amount = change.kind === 'change' ? change.body.amount : undefined
  const what = [t(`offline.kind.${change.kind}`, { name: names }), amount && plain(amount)]
    .filter(Boolean)
    .join(' · ')
  return (
    <li className="flex flex-wrap items-center gap-3 py-2 text-sm">
      <div className="mr-auto grid min-w-0 wrap-anywhere">
        <span className="font-medium">{what}</span>
        <span className="text-muted-foreground">{formatDay(change.date, region)}</span>
      </div>
      <Button
        variant="outline"
        aria-label={t('offline.againWhat', { name: names })}
        onClick={() => void tryAgain(change.key)}
      >
        {t('offline.again')}
      </Button>
      <Button
        variant="ghost"
        aria-label={t('offline.discardWhat', { name: names })}
        onClick={() => void discard(change.key)}
      >
        {t('offline.discard')}
      </Button>
    </li>
  )
}

/** Lets people keep their diary on this device. It is off until they ask: the device may not be theirs. */
export function KeepHere() {
  const { t } = useTranslation()
  const kept = useKept()
  const { isAuthenticated } = useAuth()
  const keep = useMutation({ mutationFn: useKeep() })
  if (!canKeep()) return null
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t('offline.title')}</h2>
        <p className="text-muted-foreground text-sm">{t(kept ? 'offline.on' : 'offline.off')}</p>
        {kept ? (
          <ConfirmButton
            label={t('offline.stop')}
            question={
              kept.changes.length > 0
                ? t('offline.stopWaiting', { count: kept.changes.length })
                : t('offline.stopQuestion')
            }
            onConfirm={() => void forgetHere()}
          >
            {t('offline.stop')}
          </ConfirmButton>
        ) : (
          <Button
            disabled={keep.isPending || !isAuthenticated}
            onClick={() => {
              keep.mutate()
            }}
          >
            {t('offline.keep')}
          </Button>
        )}
        <Problem error={keep.error} />
      </CardContent>
    </Card>
  )
}
