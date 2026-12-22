import { zodResolver } from '@hookform/resolvers/zod'
import { useId } from 'react'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { z } from 'zod'
import type { Plan, Tenant } from '@/api/client'
import { messageOf } from '@/api/problem'
import { useChangeTenant, useCreateTenant, useInviteAdmin, useTenants } from '@/api/root'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select } from '@/components/ui/select'

const types = ['GYM', 'CLINIC', 'SOLO'] as const satisfies Tenant['type'][]
const plans = ['STARTER', 'GROWTH', 'UNLIMITED'] as const satisfies Plan[]
const locales = ['es', 'en'] as const satisfies Tenant['locale'][]

/** The operator console: every tenant, none of their people. */
export function TenantsPage() {
  const { t } = useTranslation()
  return (
    <>
      <PageHeading title={t('root.title')} text={t('root.text')} />
      <div className="grid gap-6">
        <NewTenant />
        <Tenants />
      </div>
    </>
  )
}

const schema = z.object({
  name: z.string().trim().min(1, 'root.nameInvalid').max(120, 'root.nameInvalid'),
  type: z.enum(types),
  plan: z.enum(plans),
  timeZone: z.string(),
  locale: z.enum(locales),
  adminEmail: z.string().trim().pipe(z.email('members.emailInvalid')),
})

function NewTenant() {
  const { t } = useTranslation()
  const create = useCreateTenant()
  const form = useForm({
    resolver: zodResolver(schema),
    defaultValues: {
      name: '',
      type: 'GYM' as const,
      plan: 'STARTER' as const,
      timeZone: 'Europe/Madrid',
      locale: 'es' as const,
      adminEmail: '',
    },
  })
  const { errors } = form.formState
  const error = errors.name
    ? t('root.nameInvalid')
    : errors.adminEmail
      ? t('members.emailInvalid')
      : create.error && t(messageOf(create.error))
  const submit = form.handleSubmit(async (tenant) => {
    form.setFocus('name')
    try {
      await create.mutateAsync(tenant)
      form.reset()
    } catch {
      // `create.error` shows it; the input stays for another try.
    }
  })
  return (
    <Card>
      <CardContent>
        <form noValidate onSubmit={(event) => void submit(event)} className="grid gap-4">
          <h2 className="font-semibold">{t('root.new')}</h2>
          <div className="grid gap-4 sm:grid-cols-2">
            <div className="grid gap-2">
              <Label htmlFor="name">{t('root.name')}</Label>
              <Input
                id="name"
                autoComplete="off"
                aria-invalid={!!errors.name}
                aria-describedby="create-message"
                {...form.register('name')}
              />
            </div>
            <div className="grid gap-2">
              <Label htmlFor="adminEmail">{t('root.adminEmail')}</Label>
              <Input
                id="adminEmail"
                type="email"
                autoComplete="off"
                aria-invalid={!!errors.adminEmail}
                aria-describedby="create-message"
                {...form.register('adminEmail')}
              />
            </div>
            <div className="grid gap-2">
              <Label htmlFor="type">{t('root.type')}</Label>
              <Select id="type" {...form.register('type')}>
                {types.map((type) => (
                  <option key={type} value={type}>
                    {t(`root.types.${type}`)}
                  </option>
                ))}
              </Select>
            </div>
            <div className="grid gap-2">
              <Label htmlFor="plan">{t('root.plan')}</Label>
              <Select id="plan" {...form.register('plan')}>
                {plans.map((plan) => (
                  <option key={plan} value={plan}>
                    {t(`root.plans.${plan}`)}
                  </option>
                ))}
              </Select>
            </div>
            <div className="grid gap-2">
              <Label htmlFor="timeZone">{t('root.timeZone')}</Label>
              <Select id="timeZone" {...form.register('timeZone')}>
                {Intl.supportedValuesOf('timeZone').map((zone) => (
                  <option key={zone}>{zone}</option>
                ))}
              </Select>
            </div>
            <div className="grid gap-2">
              <Label htmlFor="locale">{t('language.label')}</Label>
              <Select id="locale" {...form.register('locale')}>
                {locales.map((locale) => (
                  <option key={locale} value={locale}>
                    {t(`language.${locale}`)}
                  </option>
                ))}
              </Select>
            </div>
          </div>
          <Button type="submit" className="justify-self-start" disabled={create.isPending}>
            {t('root.create')}
          </Button>
          <p id="create-message" aria-live="polite" className="min-h-5 text-sm">
            {error ? (
              <span className="text-destructive">{error}</span>
            ) : (
              create.isSuccess && t('root.created', { name: create.variables.name })
            )}
          </p>
        </form>
      </CardContent>
    </Card>
  )
}

function Tenants() {
  const { t } = useTranslation()
  const tenants = useTenants()
  if (tenants.isPending) return <Loading />
  if (!tenants.data) return <LoadError error={tenants.error} retry={() => void tenants.refetch()} />
  const rows = tenants.data.pages.flatMap((page) => page.items)
  return (
    <section aria-labelledby="tenants" className="grid gap-3">
      <h2 id="tenants" className="font-semibold">
        {t('root.list')}
      </h2>
      {rows.length === 0 && <p className="text-muted-foreground">{t('root.empty')}</p>}
      <ul className="grid gap-3">
        {rows.map((tenant) => (
          <li key={tenant.id}>
            <TenantCard tenant={tenant} />
          </li>
        ))}
      </ul>
      {tenants.hasNextPage && (
        <Button
          variant="outline"
          className="justify-self-center"
          disabled={tenants.isFetchingNextPage}
          onClick={() => void tenants.fetchNextPage()}
        >
          {t('common.more')}
        </Button>
      )}
    </section>
  )
}

function TenantCard({ tenant: { id, name, type, plan, status } }: { tenant: Tenant }) {
  const { t } = useTranslation()
  const change = useChangeTenant()
  const invite = useInviteAdmin(id)
  const field = useId()
  const error = change.error ?? invite.error
  const active = status === 'ACTIVE'
  return (
    <Card>
      <CardContent className="grid gap-4">
        <div className="flex flex-wrap items-center gap-3">
          <span className="grid min-w-48 flex-1">
            <span className="font-medium wrap-anywhere">{name}</span>
            <span className="text-muted-foreground text-sm">
              {t(`root.types.${type}`)}
              {' · '}
              {t(`root.statuses.${status}`)}
            </span>
          </span>
          <Select
            aria-label={t('root.planOf', { name })}
            value={plan}
            disabled={change.isPending}
            onChange={(event) => {
              change.mutate({ id, plan: event.target.value as Plan })
            }}
          >
            {plans.map((option) => (
              <option key={option} value={option}>
                {t(`root.plans.${option}`)}
              </option>
            ))}
          </Select>
          <ConfirmButton
            label={t(active ? 'root.suspendName' : 'root.reactivateName', { name })}
            question={t(active ? 'root.suspendQuestion' : 'root.reactivateQuestion', { name })}
            disabled={change.isPending}
            onConfirm={() => {
              change.mutate({ id, status: active ? 'SUSPENDED' : 'ACTIVE' })
            }}
          >
            {t(active ? 'root.suspend' : 'root.reactivate')}
          </ConfirmButton>
        </div>
        <details>
          <summary className="text-muted-foreground cursor-pointer text-sm">
            {t('root.inviteAgain')}
          </summary>
          <form
            className="mt-3 flex flex-wrap items-end gap-3"
            onSubmit={(event) => {
              event.preventDefault()
              const email = new FormData(event.currentTarget).get('email')
              if (typeof email === 'string') invite.mutate(email.trim())
            }}
          >
            <div className="grid flex-1 gap-2">
              <Label htmlFor={field}>{t('root.adminEmail')}</Label>
              <Input id={field} name="email" type="email" required autoComplete="off" />
            </div>
            <Button type="submit" variant="outline" disabled={invite.isPending}>
              {t('members.send')}
            </Button>
          </form>
        </details>
        <p aria-live="polite" className="text-sm empty:hidden">
          {error ? (
            <span className="text-destructive">{t(messageOf(error))}</span>
          ) : (
            invite.isSuccess && t('members.sent', { email: invite.variables })
          )}
        </p>
      </CardContent>
    </Card>
  )
}
