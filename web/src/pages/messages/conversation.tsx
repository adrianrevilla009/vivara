import { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router'
import { nameOf, useConversation, useMarkRead, useReadsMessages, type Loaded } from '@/api/chat'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading } from '@/components/load-error'
import { Members } from '@/components/messages/members'
import { Written } from '@/components/messages/written'
import { WriteForm } from '@/components/messages/write-form'
import { Button } from '@/components/ui/button'
import { useVisible } from '@/lib/visible'
import { useActive } from '@/tenancy/active'

export function ConversationPage() {
  const { id = '' } = useParams()
  const { t } = useTranslation()
  useReadsMessages()
  const conversation = useConversation(id)
  if (conversation.isPending) return <Loading />
  if (!conversation.data) {
    return (
      <>
        <PageHeading title={t('messages.title')} />
        <LoadError error={conversation.error} retry={() => void conversation.refetch()} />
      </>
    )
  }
  return <Open key={id} loaded={conversation.data} />
}

function Open({ loaded }: { loaded: Loaded }) {
  const { t } = useTranslation()
  const { person } = useActive()
  const { conversation, messages } = loaded
  const { id, title, members } = conversation
  const others = members.filter(({ personId, here }) => here && personId !== person)

  const { mutate: markRead } = useMarkRead(id)
  const visible = useVisible()
  const last = messages.at(-1)?.number ?? 0
  const read = members.find(({ personId }) => personId === person)?.read ?? 0
  useEffect(() => {
    if (visible && last > read) markRead(last)
  }, [visible, last, read, markRead])

  return (
    <>
      <PageHeading
        title={nameOf(conversation, person, t('conversation.former'))}
        {...(title && { text: others.map(({ name }) => name).join(', ') })}
      />
      <div className="grid max-w-3xl gap-4">
        <Button asChild variant="outline" className="justify-self-start">
          <Link to="/messages">{t('conversation.back')}</Link>
        </Button>
        <Written loaded={loaded} />
        <WriteForm id={id} last={last} />
        {title && <Members conversation={conversation} title={title} />}
      </div>
    </>
  )
}
