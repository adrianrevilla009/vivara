import { useTranslation } from 'react-i18next'
import { Link } from 'react-router'
import { nameOf, useConversations, useReadsMessages } from '@/api/chat'
import type { Conversation } from '@/api/client'
import { PageHeading } from '@/components/layout/page-heading'
import { LoadError, Loading, Problem } from '@/components/load-error'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import { useAmounts } from '@/lib/amounts'
import { formatInstant } from '@/lib/times'
import { useActive } from '@/tenancy/active'

export function MessagesPage() {
  const { t } = useTranslation()
  const { may } = useActive()
  useReadsMessages()
  const conversations = useConversations()
  const all = conversations.data?.pages.flatMap(({ items }) => items)
  return (
    <>
      <PageHeading title={t('messages.title')} text={t('messages.text')} />
      <div className="grid gap-6">
        <div className="flex flex-wrap gap-3">
          <Button asChild>
            <Link to="/messages/new">{t('messages.new')}</Link>
          </Button>
          {may('chat:moderate') && (
            <Button asChild variant="outline">
              <Link to="/messages/reports">{t('messages.toReports')}</Link>
            </Button>
          )}
        </div>
        {conversations.isPending && <Loading />}
        {conversations.isError && !all && (
          <LoadError error={conversations.error} retry={() => void conversations.refetch()} />
        )}
        {all?.length === 0 && (
          <Card>
            <p className="text-muted-foreground p-10 text-center">{t('messages.empty')}</p>
          </Card>
        )}
        {all && all.length > 0 && (
          <Card>
            <ul className="divide-y" aria-label={t('messages.list')}>
              {all.map((one) => (
                <Row key={one.id} conversation={one} />
              ))}
            </ul>
          </Card>
        )}
        {conversations.hasNextPage && (
          <Button
            variant="outline"
            className="justify-self-center"
            disabled={conversations.isFetchingNextPage}
            onClick={() => void conversations.fetchNextPage()}
          >
            {t('messages.more')}
          </Button>
        )}
        {conversations.isFetchNextPageError && <Problem error={conversations.error} />}
      </div>
    </>
  )
}

function Row({ conversation }: { conversation: Conversation }) {
  const { t } = useTranslation()
  const { person } = useActive()
  const { region } = useAmounts()
  const { id, last, activeAt, unread } = conversation
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone
  return (
    <li>
      <Link
        to={`/messages/${id}`}
        className="focus-visible:ring-ring/60 hover:bg-muted/50 flex items-center gap-4 px-5 py-4 text-sm outline-none focus-visible:ring-[3px]"
      >
        <span className="grid min-w-0 flex-1 gap-0.5">
          <span className="text-base font-medium wrap-anywhere">
            {nameOf(conversation, person, t('conversation.former'))}
          </span>
          <span className="text-muted-foreground">
            {last === 0
              ? t('messages.nothingWritten')
              : t('messages.lastAt', { time: formatInstant(activeAt, here, region) })}
          </span>
        </span>
        {unread > 0 && (
          <span className="bg-primary text-primary-foreground shrink-0 rounded-full px-2.5 py-0.5 text-xs font-medium">
            {t('messages.unread', { count: unread })}
          </span>
        )}
      </Link>
    </li>
  )
}
