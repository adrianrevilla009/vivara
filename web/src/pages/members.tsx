import { zodResolver } from '@hookform/resolvers/zod'
import { useForm } from 'react-hook-form'
import { useTranslation } from 'react-i18next'
import { z } from 'zod'
import type { Role } from '@/api/client'
import { messageOf } from '@/api/problem'
import {
  useChangeRole,
  useInvitations,
  useInvite,
  useMembers,
  useOverview,
  useRemoveMember,
  useRevoke,
} from '@/api/tenant'
import { ConfirmButton } from '@/components/confirm-button'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select } from '@/components/ui/select'
import { regionOf } from '@/i18n/i18n'
import { useActive } from '@/tenancy/active'

const roles = [
  'CLIENT',
  'COACH',
  'NUTRITIONIST',
  'INSTRUCTOR',
  'FRONT_DESK',
  'ADMIN',
] as const satisfies Role[]

export function MembersPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  if (!may('members:read')) {
    return <PageHeading title={t('members.title')} text={t('problem.forbidden')} />
  }
  return (
    <>
      <PageHeading title={t('members.title')} text={t('members.text')} />
      <div className="grid gap-6">
        <Usage />
        {may('members:invite') && <Invite />}
        <Members />
        <Invitations />
      </div>
    </>
  )
}

function Usage() {
  const { t } = useTranslation()
  const { data } = useOverview()
  if (!data) return null
  const show = ({ used, limit }: { used: number; limit: number | null }) =>
    limit === null ? String(used) : t('members.usedOf', { used, limit })
  return (
    <dl className="flex gap-8">
      <div>
        <dt className="text-muted-foreground text-sm">{t('members.staff')}</dt>
        <dd className="text-xl font-semibold tabular-nums">{show(data.staff)}</dd>
      </div>
      <div>
        <dt className="text-muted-foreground text-sm">{t('members.clients')}</dt>
        <dd className="text-xl font-semibold tabular-nums">{show(data.clients)}</dd>
      </div>
    </dl>
  )
}

const schema = z.object({
  email: z.string().trim().pipe(z.email('members.emailInvalid')),
  role: z.enum(roles),
})

function Invite() {
  const { t } = useTranslation()
  const { may } = useActive()
  const invite = useInvite()
  const form = useForm({
    resolver: zodResolver(schema),
    defaultValues: { email: '', role: 'CLIENT' as const },
  })
  const error = form.formState.errors.email
    ? t('members.emailInvalid')
    : invite.error && t(messageOf(invite.error))
  const submit = form.handleSubmit(async (invitation) => {
    form.setFocus('email')
    try {
      await invite.mutateAsync(invitation)
      form.reset()
    } catch {
      // `invite.error` shows it; the input stays for another try.
    }
  })
  return (
    <Card>
      <CardContent>
        <form noValidate onSubmit={(event) => void submit(event)} className="grid gap-4">
          <h2 className="font-semibold">{t('members.invite')}</h2>
          <div className="grid gap-4 sm:grid-cols-[1fr_auto_auto] sm:items-end">
            <div className="grid gap-2">
              <Label htmlFor="email">{t('members.email')}</Label>
              <Input
                id="email"
                type="email"
                autoComplete="off"
                aria-invalid={!!error}
                aria-describedby="invite-message"
                {...form.register('email')}
              />
            </div>
            <div className="grid gap-2">
              <Label htmlFor="role">{t('members.role')}</Label>
              <Select id="role" {...form.register('role')}>
                {roles
                  .filter((role) => role === 'CLIENT' || may('members:manage'))
                  .map((role) => (
                    <option key={role} value={role}>
                      {t(`role.${role}`)}
                    </option>
                  ))}
              </Select>
            </div>
            <Button type="submit" disabled={invite.isPending}>
              {t('members.send')}
            </Button>
          </div>
          <p id="invite-message" aria-live="polite" className="min-h-5 text-sm">
            {error ? (
              <span className="text-destructive">{error}</span>
            ) : (
              invite.isSuccess && t('members.sent', { email: invite.variables.email })
            )}
          </p>
        </form>
      </CardContent>
    </Card>
  )
}

function Members() {
  const { t } = useTranslation()
  const { may } = useActive()
  const members = useMembers()
  const me = useOverview().data?.me.memberId
  const change = useChangeRole()
  const remove = useRemoveMember()
  const error = change.error ?? remove.error
  if (members.isPending) return <Loading />
  if (!members.data) return <LoadError error={members.error} retry={() => void members.refetch()} />
  const manage = may('members:manage')
  return (
    <section aria-labelledby="members" className="grid gap-3">
      <h2 id="members" className="font-semibold">
        {t('members.list')}
      </h2>
      {error && (
        <p role="alert" className="text-destructive text-sm">
          {t(messageOf(error))}
        </p>
      )}
      <Card>
        <ul className="divide-y">
          {members.data.pages
            .flatMap((page) => page.items)
            .map(({ id, name, email, role }) => (
              <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
                <span className="grid min-w-48 flex-1">
                  <span className="font-medium wrap-anywhere">{name ?? email}</span>
                  <span className="text-muted-foreground text-sm wrap-anywhere">{email}</span>
                </span>
                {manage && id !== me ? (
                  <>
                    <Select
                      aria-label={t('members.roleOf', { name: name ?? email })}
                      value={role}
                      disabled={change.isPending}
                      onChange={(event) => {
                        change.mutate({ id, role: event.target.value as Role })
                      }}
                    >
                      {roles.map((option) => (
                        <option key={option} value={option}>
                          {t(`role.${option}`)}
                        </option>
                      ))}
                    </Select>
                    <ConfirmButton
                      label={t('members.removeName', { name: name ?? email })}
                      question={t('members.removeQuestion', { name: name ?? email })}
                      disabled={remove.isPending}
                      onConfirm={() => {
                        remove.mutate(id)
                      }}
                    >
                      {t('members.remove')}
                    </ConfirmButton>
                  </>
                ) : (
                  <span className="text-muted-foreground text-sm">{t(`role.${role}`)}</span>
                )}
              </li>
            ))}
        </ul>
      </Card>
      {members.hasNextPage && (
        <Button
          variant="outline"
          className="justify-self-center"
          disabled={members.isFetchingNextPage}
          onClick={() => void members.fetchNextPage()}
        >
          {t('common.more')}
        </Button>
      )}
    </section>
  )
}

function Invitations() {
  const { t, i18n } = useTranslation()
  const { may } = useActive()
  const invitations = useInvitations()
  const revoke = useRevoke()
  if (invitations.isPending) return <Loading />
  if (!invitations.data) {
    return <LoadError error={invitations.error} retry={() => void invitations.refetch()} />
  }
  const rows = invitations.data.pages.flatMap((page) => page.items)
  const date = new Intl.DateTimeFormat(regionOf(i18n.language), { dateStyle: 'medium' })
  return (
    <section aria-labelledby="invitations" className="grid gap-3">
      <h2 id="invitations" className="font-semibold">
        {t('members.invitations')}
      </h2>
      {revoke.error && (
        <p role="alert" className="text-destructive text-sm">
          {t(messageOf(revoke.error))}
        </p>
      )}
      <Card>
        {rows.length === 0 && (
          <p className="text-muted-foreground p-5 text-sm">{t('members.noInvitations')}</p>
        )}
        <ul className="divide-y">
          {rows.map(({ id, email, role, expiresAt }) => (
            <li key={id} className="flex flex-wrap items-center gap-3 px-5 py-3">
              <span className="grid min-w-48 flex-1">
                <span className="font-medium wrap-anywhere">{email}</span>
                <span className="text-muted-foreground text-sm">
                  {t(`role.${role}`)}
                  {' · '}
                  {t('members.expires', { date: date.format(new Date(expiresAt)) })}
                </span>
              </span>
              {may(role === 'CLIENT' ? 'members:invite' : 'members:manage') && (
                <Button
                  variant="outline"
                  aria-label={t('members.revokeName', { email })}
                  disabled={revoke.isPending}
                  onClick={() => {
                    revoke.mutate(id)
                  }}
                >
                  {t('members.revoke')}
                </Button>
              )}
            </li>
          ))}
        </ul>
      </Card>
      {invitations.hasNextPage && (
        <Button
          variant="outline"
          className="justify-self-center"
          disabled={invitations.isFetchingNextPage}
          onClick={() => void invitations.fetchNextPage()}
        >
          {t('common.more')}
        </Button>
      )}
    </section>
  )
}
