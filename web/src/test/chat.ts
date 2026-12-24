import type { Conversation, Message } from '@/api/client'
import { inHours, PERSON, uuid } from './booking'
import { json } from './fakes'

export const API = '/chat/v1'
export const ONE = `${API}/conversations/${uuid(1)}`
export const EVA = uuid(20)

export const conversation = (change: Partial<Conversation> = {}): Conversation => ({
  id: uuid(1),
  title: null,
  members: [
    { personId: EVA, name: 'Eva', read: 0, here: true },
    { personId: PERSON, name: 'Demo Owner', read: 0, here: true },
  ],
  last: 0,
  moderated: 0,
  activeAt: inHours(-1),
  unread: 0,
  ...change,
})

export const message = (number: number, text: string | null, authorId = EVA): Message => ({
  number,
  authorId,
  text,
  writtenAt: inHours(-1),
})

export const page = (...items: Conversation[]) => json({ items, next: null })

/** The stream of the service, which a test speaks through and can break. */
export function stream() {
  let controller: ReadableStreamDefaultController<Uint8Array> | undefined
  let opened = 0
  return {
    opened: () => opened,
    open: (_body: unknown, _query: URLSearchParams, signal: AbortSignal) => {
      opened++
      const body = new ReadableStream<Uint8Array>({
        start: (one) => {
          controller = one
          signal.addEventListener('abort', () => {
            one.error(signal.reason)
          })
        },
      })
      return new Response(body, { headers: { 'Content-Type': 'text/event-stream' } })
    },
    say: (event: string, data: object = {}) => {
      const text = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`
      controller?.enqueue(new TextEncoder().encode(text))
    },
    /** A piece of the stream, wherever it was cut. */
    send: (text: string) => controller?.enqueue(new TextEncoder().encode(text)),
    fail: () => controller?.error(new TypeError('network error')),
    end: () => controller?.close(),
  }
}
