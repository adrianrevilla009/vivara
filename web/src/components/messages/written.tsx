import { useLayoutEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { NOBODY, nameOf, useOlder, useUnsent, useWrite, type Loaded, type Unsent } from '@/api/chat'
import type { Conversation, Message } from '@/api/client'
import { Problem } from '@/components/load-error'
import { ReportForm } from '@/components/messages/report-form'
import { Button } from '@/components/ui/button'
import { useAmounts } from '@/lib/amounts'
import { formatInstant } from '@/lib/times'
import { cn } from '@/lib/utils'
import { useActive } from '@/tenancy/active'

/** What was written and, below, what is still on its way. */
export function Written({ loaded: { conversation, messages } }: { loaded: Loaded }) {
  const { t } = useTranslation()
  const { person } = useActive()
  const older = useOlder(conversation.id)
  const unsent = useUnsent(conversation.id, messages, person)
  const first = messages[0]?.number ?? 1
  const last = messages.at(-1)?.number ?? 0
  const lastOfMine = messages.findLast(({ authorId }) => authorId === person)?.number
  const box = useKeptAtEnd(last + unsent.length)
  return (
    <div
      ref={box}
      role="log"
      tabIndex={0}
      aria-label={t('conversation.messages', {
        name: nameOf(conversation, person, t('conversation.former')),
      })}
      className="bg-card focus-visible:ring-ring/60 flex h-[55svh] min-h-64 flex-col gap-3 overflow-y-auto rounded-xl border p-4 outline-none focus-visible:ring-[3px]"
    >
      {first > 1 && (
        <Button
          variant="outline"
          className="shrink-0 self-center"
          disabled={older.isPending}
          onClick={() => {
            older.mutate(first)
          }}
        >
          {t('conversation.older')}
        </Button>
      )}
      <Problem error={older.error} />
      {last === 0 && unsent.length === 0 && (
        <p className="text-muted-foreground m-auto text-sm">{t('conversation.empty')}</p>
      )}
      {messages.map((message) => (
        <Bubble key={message.number} conversation={conversation} message={message}>
          {message.number === lastOfMine && (
            <ReadBy conversation={conversation} number={message.number} />
          )}
        </Bubble>
      ))}
      {unsent.map((one) => (
        <OnItsWay key={one.key} id={conversation.id} message={one} />
      ))}
    </div>
  )
}

/** Follows new messages, unless the person has scrolled up to read. */
function useKeptAtEnd(count: number) {
  const box = useRef<HTMLDivElement>(null)
  const seen = useRef({ count: -1, height: 0 })
  useLayoutEffect(() => {
    const element = box.current
    if (!element) return
    const { scrollTop, clientHeight, scrollHeight } = element
    const wasAtEnd = scrollTop + clientHeight >= seen.current.height - 80
    if (count !== seen.current.count && wasAtEnd) element.scrollTop = scrollHeight
    seen.current = { count, height: scrollHeight }
  })
  return box
}

const bubble = (mine: boolean) =>
  cn(
    'grid max-w-[85%] shrink-0 gap-1 rounded-xl border px-4 py-2.5 text-sm',
    mine ? 'bg-muted self-end' : 'self-start',
  )

function Bubble({
  conversation,
  message,
  children,
}: {
  conversation: Conversation
  message: Message
  children: React.ReactNode
}) {
  const { t } = useTranslation()
  const { person } = useActive()
  const { region } = useAmounts()
  const [reporting, setReporting] = useState(false)
  const { authorId, text, writtenAt, number } = message
  const mine = authorId === person
  const author = conversation.members.find(({ personId }) => personId === authorId)
  const name = author?.name ?? t('conversation.former')
  const here = Intl.DateTimeFormat().resolvedOptions().timeZone
  return (
    <article className={bubble(mine)}>
      <p className="text-muted-foreground flex flex-wrap gap-x-2 text-xs">
        <span className="text-foreground font-medium">{mine ? t('conversation.you') : name}</span>
        <time dateTime={writtenAt}>{formatInstant(writtenAt, here, region)}</time>
      </p>
      {text === null ? (
        <p className="text-muted-foreground italic">
          {t(authorId === NOBODY ? 'conversation.erased' : 'conversation.hidden')}
        </p>
      ) : (
        <p className="wrap-anywhere whitespace-pre-wrap">{text}</p>
      )}
      {children}
      {!mine && text !== null && !reporting && (
        <Button
          variant="ghost"

          className="text-muted-foreground -ml-3 justify-self-start text-xs"
          aria-label={t('conversation.reportOf', { name })}
          onClick={() => {
            setReporting(true)
          }}
        >
          {t('conversation.report')}
        </Button>
      )}
      {reporting && (
        <ReportForm
          id={conversation.id}
          number={number}
          onCancel={() => {
            setReporting(false)
          }}
        />
      )}
    </article>
  )
}

/** Below the last message of the person: who has read it. */
function ReadBy({ conversation, number }: { conversation: Conversation; number: number }) {
  const { t } = useTranslation()
  const { person } = useActive()
  const others = conversation.members.filter(({ personId, here }) => here && personId !== person)
  const read = others.filter((one) => one.read >= number).length
  if (read === 0) return null
  return (
    <p className="text-muted-foreground text-xs">
      {conversation.title
        ? t('conversation.readBy', { read, all: others.length })
        : t('conversation.read')}
    </p>
  )
}

function OnItsWay({ id, message }: { id: string; message: Unsent }) {
  const { t } = useTranslation()
  const write = useWrite(id)
  const { text, key, after, error, forget } = message
  return (
    <article className={bubble(true)}>
      <p className="wrap-anywhere whitespace-pre-wrap">{text}</p>
      {!error && <p className="text-muted-foreground text-xs">{t('conversation.sending')}</p>}
      {error && (
        <>
          <p className="text-destructive text-xs">{t('conversation.notSent')}</p>
          <Problem error={error} />
          <div className="flex flex-wrap gap-2">
            <Button
              variant="outline"

              onClick={() => {
                forget()
                // The same key: if it did arrive after all, it stays one message.
                write.mutate({ text, key, after })
              }}
            >
              {t('conversation.again')}
            </Button>
            <Button variant="ghost" onClick={forget}>
              {t('conversation.discard')}
            </Button>
          </div>
        </>
      )}
    </article>
  )
}
