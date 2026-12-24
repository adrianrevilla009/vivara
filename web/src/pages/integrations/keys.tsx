import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import type { ApiKey } from '@/api/client'
import { useApiKeys, useCreateApiKey, useEndApiKey } from '@/api/integration'
import { FormCard } from '@/components/booking/form-card'
import { ConfirmButton } from '@/components/confirm-button'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { Card, CardContent } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatDate } from '@/lib/times'
import { Checks } from '@/pages/integrations/checks'
import { Secret } from '@/pages/integrations/secret'

type Permission = ApiKey['permissions'][number]
const PERMISSIONS = [
  'members:read',
  'classes:manage',
  'bookings:manage',
  'credits:manage',
] as const satisfies Permission[]
const words = {
  'members:read': 'integrations.permissions.members',
  'classes:manage': 'integrations.permissions.classes',
  'bookings:manage': 'integrations.permissions.bookings',
  'credits:manage': 'integrations.permissions.credits',
} as const satisfies Record<Permission, string>

export function Keys() {
  const { t } = useTranslation()
  const keys = useApiKeys()
  return (
    <>
      <Card>
        <CardContent className="grid gap-4">
          <h2 className="font-semibold">{t('integrations.keys.title')}</h2>
          <p className="text-muted-foreground text-sm">{t('integrations.keys.text')}</p>
          {keys.isPending && <Loading />}
          {keys.isError && !keys.data && (
            <LoadError error={keys.error} retry={() => void keys.refetch()} />
          )}
          {keys.data?.length === 0 && <p className="text-sm">{t('integrations.keys.none')}</p>}
          {!!keys.data?.length && (
            <ul className="divide-y">
              {keys.data.map((key) => (
                <Key key={key.id} apiKey={key} />
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
      <NewKey />
    </>
  )
}

function Key({ apiKey: { id, name, permissions, createdAt } }: { apiKey: ApiKey }) {
  const { t } = useTranslation()
  const { region } = useAmounts()
  const end = useEndApiKey()
  return (
    <li className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3">
      <div className="grid">
        <span className="font-medium wrap-anywhere">{name}</span>
        <span className="text-muted-foreground text-sm">
          {permissions.map((one) => t(words[one])).join(' · ')}
        </span>
        <span className="text-muted-foreground text-sm">
          {t('integrations.keys.since', { date: formatDate(createdAt, region) })}
        </span>
      </div>
      <div className="ml-auto grid justify-items-end gap-1">
        <ConfirmButton
          label={t('integrations.keys.end', { name })}
          question={t('integrations.keys.endQuestion', { name })}
          disabled={end.isPending}
          onConfirm={() => {
            end.mutate(id)
          }}
        >
          {t('form.remove')}
        </ConfirmButton>
        <Problem error={end.error} />
      </div>
    </li>
  )
}

function NewKey() {
  const { t } = useTranslation()
  const create = useCreateApiKey()
  const [name, setName] = useState('')
  const [permissions, setPermissions] = useState<Permission[]>([])
  const [checked, setChecked] = useState(false)
  const isNamed = name.trim() !== ''
  return (
    <>
      <FormCard
        title={t('integrations.keys.new')}
        action={t('integrations.keys.create')}
        sending={create}
        onSubmit={() => {
          setChecked(true)
          if (!isNamed || permissions.length === 0) return
          create.mutate(
            { name: name.trim(), permissions },
            {
              onSuccess: () => {
                setName('')
                setPermissions([])
                setChecked(false)
              },
            },
          )
        }}
      >
        <Field
          label={t('integrations.keys.name')}
          maxLength={80}
          value={name}
          error={checked && !isNamed ? t('integrations.keys.nameNeeded') : undefined}
          onChange={(event) => {
            setName(event.target.value)
          }}
        />
        <Checks
          title={t('integrations.keys.may')}
          all={PERMISSIONS}
          chosen={permissions}
          error={checked && permissions.length === 0 ? t('integrations.oneNeeded') : undefined}
          nameOf={(one) => t(words[one])}
          onChange={setPermissions}
        />
      </FormCard>
      {create.data && (
        <Secret
          title={t('integrations.keys.made')}
          values={{ client_id: create.data.clientId, client_secret: create.data.clientSecret }}
        />
      )}
    </>
  )
}
