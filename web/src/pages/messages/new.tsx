import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router'
import { useBeginGroup, usePeople, useReadsMessages, useWriteTo } from '@/api/chat'
import type { ChatPerson } from '@/api/client'
import { FormCard } from '@/components/booking/form-card'
import { PersonPicker } from '@/components/booking/person-picker'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Field } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { useActive } from '@/tenancy/active'

const LONGEST_NAME = 80
const MOST = 49

export function NewConversationPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  const navigate = useNavigate()
  useReadsMessages()
  const write = useWriteTo()
  const open = (id: string) => void navigate(`/messages/${id}`)
  const writeTo = (person: ChatPerson) => {
    write.mutate(person, { onSuccess: open })
  }
  const staff = may('members:read')
  return (
    <>
      <PageHeading title={t('newConversation.title')} text={t('newConversation.text')} />
      <div className="grid max-w-3xl gap-6">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/messages">{t('conversation.back')}</Link>
        </Button>
        <Problem error={write.error} />
        {staff && (
          <Card>
            <CardContent>
              <PersonPicker
                label={t('newConversation.find')}
                disabled={write.isPending}
                onPick={(person) => {
                  writeTo(named(person))
                }}
              />
            </CardContent>
          </Card>
        )}
        <Team disabled={write.isPending} onPick={writeTo} />
        {staff && <GroupForm onBegun={open} />}
      </div>
    </>
  )
}

const named = ({
  personId,
  name,
  email,
}: {
  personId: string
  name: string | null
  email: string
}): ChatPerson => ({ personId, name: (name ?? email).slice(0, LONGEST_NAME) })

/** Staff who read their messages. */
function Team({ disabled, onPick }: { disabled: boolean; onPick: (person: ChatPerson) => void }) {
  const { t } = useTranslation()
  const people = usePeople()
  if (people.isPending) return <Loading />
  if (!people.data) {
    return <LoadError error={people.error} retry={() => void people.refetch()} />
  }
  return (
    <Card>
      <CardContent className="grid gap-4">
        <h2 className="font-semibold">{t('newConversation.team')}</h2>
        {people.data.length === 0 && (
          <p className="text-muted-foreground text-sm">{t('newConversation.nobody')}</p>
        )}
        {people.data.length > 0 && (
          <ul className="grid gap-2" aria-label={t('newConversation.team')}>
            {people.data.map((person) => (
              <li key={person.personId}>
                <Button
                  variant="outline"
                  className="h-auto w-full justify-start rounded-xl py-2 text-left whitespace-normal"
                  disabled={disabled}
                  onClick={() => {
                    onPick(person)
                  }}
                >
                  {t('newConversation.write', { name: person.name })}
                </Button>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  )
}

function GroupForm({ onBegun }: { onBegun: (id: string) => void }) {
  const { t } = useTranslation()
  const { person: self } = useActive()
  const [title, setTitle] = useState('')
  const [members, setMembers] = useState<ChatPerson[]>([])
  const begin = useBeginGroup()
  const ready = title.trim() !== '' && members.length > 0
  return (
    <FormCard
      title={t('newConversation.group')}
      action={t('newConversation.create')}
      sending={begin}
      onSubmit={() => {
        if (ready) begin.mutate({ title: title.trim(), members }, { onSuccess: onBegun })
      }}
    >
      <Field
        label={t('newConversation.groupName')}
        maxLength={LONGEST_NAME}
        value={title}
        onChange={(event) => {
          setTitle(event.target.value)
        }}
      />
      <PersonPicker
        label={t('newConversation.addMember')}
        disabled={members.length >= MOST}
        onPick={(picked) => {
          const known = [self, ...members.map(({ personId }) => personId)]
          if (!known.includes(picked.personId)) setMembers([...members, named(picked)])
        }}
      />
      {members.length > 0 && (
        <ul className="grid gap-2" aria-label={t('newConversation.members')}>
          {members.map(({ personId, name }) => (
            <li key={personId} className="flex items-center justify-between gap-3 text-sm">
              <span className="min-w-0 wrap-anywhere">{name}</span>
              <Button
                type="button"
                variant="outline"

                aria-label={t('newConversation.remove', { name })}
                onClick={() => {
                  setMembers(members.filter((one) => one.personId !== personId))
                }}
              >
                {t('conversation.remove')}
              </Button>
            </li>
          ))}
        </ul>
      )}
      {!ready && <p className="text-muted-foreground text-sm">{t('newConversation.needed')}</p>}
    </FormCard>
  )
}
