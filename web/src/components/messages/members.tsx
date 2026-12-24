import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router'
import { useChangeMember } from '@/api/chat'
import type { Conversation } from '@/api/client'
import { PersonPicker } from '@/components/booking/person-picker'
import { ConfirmButton } from '@/components/confirm-button'
import { Problem } from '@/components/load-error'
import { Card, CardContent } from '@/components/ui/card'
import { useActive } from '@/tenancy/active'

/** Who is in a group. Staff change it; everybody can leave. */
export function Members({ conversation, title }: { conversation: Conversation; title: string }) {
  const { t } = useTranslation()
  const { person, may } = useActive()
  const navigate = useNavigate()
  const change = useChangeMember(conversation.id)
  const staff = may('members:read')
  const here = conversation.members.filter((one) => one.here)
  return (
    <Card>
      <CardContent className="grid gap-4">
        <h2 className="font-semibold">{t('conversation.members')}</h2>
        <ul className="grid gap-2" aria-label={t('conversation.members')}>
          {here.map(({ personId, name }) => (
            <li key={personId} className="flex items-center justify-between gap-3 text-sm">
              <span className="min-w-0 wrap-anywhere">{name}</span>
              {staff && personId !== person && (
                <ConfirmButton
                  label={t('conversation.removeOf', { name })}
                  question={t('conversation.removeQuestion', { name })}
                  disabled={change.isPending}
                  onConfirm={() => {
                    change.mutate({ remove: personId })
                  }}
                >
                  {t('conversation.remove')}
                </ConfirmButton>
              )}
            </li>
          ))}
        </ul>
        {staff && (
          <PersonPicker
            label={t('conversation.add')}
            disabled={change.isPending}
            onPick={({ personId, name, email }) => {
              change.mutate({ add: { personId, name: name ?? email } })
            }}
          />
        )}
        <Problem error={change.error} />
        <div>
          <ConfirmButton
            label={t('conversation.leave')}
            question={t('conversation.leaveQuestion', { name: title })}
            disabled={change.isPending}
            onConfirm={() => {
              if (!person) return
              change.mutate({ remove: person }, { onSuccess: () => void navigate('/messages') })
            }}
          >
            {t('conversation.leave')}
          </ConfirmButton>
        </div>
      </CardContent>
    </Card>
  )
}
