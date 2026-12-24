import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { Webhook, WebhookDelivery } from '@/api/client'
import {
  useAddWebhook,
  useDeliveries,
  useRemoveWebhook,
  useSendAgain,
  useSwitchOnWebhook,
  useWebhooks,
} from '@/api/integration'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatInstant } from '@/lib/times'
import { Checks } from '@/pages/integrations/checks'
import { Secret } from '@/pages/integrations/secret'

type EventType = Webhook['events'][number]
const EVENTS = [
  'member.changed',
  'booking.changed',
  'appointment.changed',
] as const satisfies EventType[]
const words = {
  'member.changed': 'integrations.events.member',
  'booking.changed': 'integrations.events.booking',
  'appointment.changed': 'integrations.events.appointment',
} as const satisfies Record<EventType, string>

export function Webhooks() {
  const { t } = useTranslation()
  const webhooks = useWebhooks()
  return (
    <>
      <Card>
        <CardContent className="grid gap-4">
          <h2 className="font-semibold">{t('integrations.webhooks.title')}</h2>
          <p className="text-muted-foreground text-sm">{t('integrations.webhooks.text')}</p>
          {webhooks.isPending && <Loading />}
          {webhooks.isError && !webhooks.data && (
            <LoadError error={webhooks.error} retry={() => void webhooks.refetch()} />
          )}
          {webhooks.data?.length === 0 && (
            <p className="text-sm">{t('integrations.webhooks.none')}</p>
          )}
          {!!webhooks.data?.length && (
            <ul className="divide-y">
              {webhooks.data.map((webhook) => (
                <One key={webhook.id} webhook={webhook} />
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
      <NewWebhook />
    </>
  )
}

function One({ webhook: { id, url, events, failingSince, on } }: { webhook: Webhook }) {
  const { t } = useTranslation()
  const remove = useRemoveWebhook()
  const switchOn = useSwitchOnWebhook()
  const [open, setOpen] = useState(false)
  const state = on ? (failingSince ? 'failing' : 'on') : 'off'
  return (
    <li className="grid gap-3 py-3">
      <div className="grid gap-1">
        <span className="font-medium wrap-anywhere">{url}</span>
        <span className="text-muted-foreground text-sm">
          {events.map((one) => t(words[one])).join(' · ')}
        </span>
        <span className={state === 'on' ? 'text-sm' : 'text-destructive text-sm'}>
          {t(`integrations.webhooks.state.${state}`)}
        </span>
      </div>
      <div className="flex flex-wrap gap-3">
        {!on && (
          <Button
            aria-label={t('integrations.webhooks.switchOnWhat', { url })}
            disabled={switchOn.isPending}
            onClick={() => {
              switchOn.mutate(id)
            }}
          >
            {t('integrations.webhooks.switchOn')}
          </Button>
        )}
        <Button
          variant="outline"
          aria-expanded={open}
          aria-label={t('integrations.webhooks.sentTo', { url })}
          onClick={() => {
            setOpen(!open)
          }}
        >
          {t('integrations.webhooks.sent')}
        </Button>
        <ConfirmButton
          label={t('integrations.webhooks.remove', { url })}
          question={t('integrations.webhooks.removeQuestion')}
          disabled={remove.isPending}
          onConfirm={() => {
            remove.mutate(id)
          }}
        >
          {t('form.remove')}
        </ConfirmButton>
      </div>
      <Problem error={remove.error ?? switchOn.error} />
      {open && <Deliveries webhook={id} />}
    </li>
  )
}

function Deliveries({ webhook }: { webhook: string }) {
  const { t } = useTranslation()
  const deliveries = useDeliveries(webhook)
  if (deliveries.isPending) return <Loading />
  if (!deliveries.data) {
    return <LoadError error={deliveries.error} retry={() => void deliveries.refetch()} />
  }
  if (deliveries.data.length === 0) {
    return <p className="text-sm">{t('integrations.webhooks.nothingSent')}</p>
  }
  return (
    <ul className="divide-y rounded-lg border px-4" aria-label={t('integrations.webhooks.sent')}>
      {deliveries.data.map((delivery) => (
        <Sent key={delivery.id} delivery={delivery} />
      ))}
    </ul>
  )
}

function Sent({
  delivery: { id, event, state, attempts, outcome, createdAt },
}: {
  delivery: WebhookDelivery
}) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const again = useSendAgain()
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone
  const when = formatInstant(createdAt, here, region, { dateStyle: 'medium', timeStyle: 'medium' })
  return (
    <li className="flex flex-wrap items-center gap-x-4 gap-y-2 py-2 text-sm">
      <div className="grid">
        <span>{when}</span>
        <span className="text-muted-foreground">
          {[t(words[event]), t('integrations.webhooks.attempts', { count: attempts }), outcome]
            .filter(Boolean)
            .join(' · ')}
        </span>
      </div>
      <span className={state === 'FAILED' ? 'text-destructive ml-auto' : 'ml-auto'}>
        {t(`integrations.webhooks.delivery.${state}`)}
      </span>
      <Button
        variant="outline"
        aria-label={t('integrations.webhooks.againWhat', { when })}
        disabled={again.isPending}
        onClick={() => {
          again.mutate(id)
        }}
      >
        {t('integrations.webhooks.again')}
      </Button>
      <Problem error={again.error} />
    </li>
  )
}

function NewWebhook() {
  const { t } = useTranslation()
  const add = useAddWebhook()
  const [url, setUrl] = useState('')
  const [events, setEvents] = useState<EventType[]>([])
  const [checked, setChecked] = useState(false)
  // Which hosts are allowed is for the service to say.
  const isAddress = /^https?:\/\/[^\s/]+/.test(url.trim())
  return (
    <>
      <FormCard
        title={t('integrations.webhooks.new')}
        action={t('integrations.webhooks.add')}
        sending={add}
        onSubmit={() => {
          setChecked(true)
          if (!isAddress || events.length === 0) return
          add.mutate(
            { url: url.trim(), events },
            {
              onSuccess: () => {
                setUrl('')
                setEvents([])
                setChecked(false)
              },
            },
          )
        }}
      >
        <Field
          type="url"
          label={t('integrations.webhooks.url')}
          placeholder="https://"
          maxLength={500}
          value={url}
          error={checked && !isAddress ? t('integrations.webhooks.urlNeeded') : undefined}
          onChange={(event) => {
            setUrl(event.target.value)
          }}
        />
        <Checks
          title={t('integrations.webhooks.hears')}
          all={EVENTS}
          chosen={events}
          error={checked && events.length === 0 ? t('integrations.oneNeeded') : undefined}
          nameOf={(one) => t(words[one])}
          onChange={setEvents}
        />
      </FormCard>
      {add.data && (
        <Secret title={t('integrations.webhooks.made')} values={{ secret: add.data.secret }} />
      )}
    </>
  )
}
