import { useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { CHAT, oneKey } from './chat'
import { ApiError, type Apis } from './client'
import { useApis } from './context'

/** The service says something at least every 15 seconds; after this silence the connection is dead. */
const SILENCE = 40_000
const LONGEST_WAIT = 30_000

/**
 * Hears from the chat service which conversations changed and reads those again. Whenever the
 * connection comes back, everything is read again: whatever happened meanwhile is not told twice.
 */
export function useChatNews(tenantId: string | undefined) {
  const { chat } = useApis()
  const queries = useQueryClient()
  useEffect(() => {
    if (!tenantId) return
    const stop = new AbortController()
    void follow(chat, queries, stop.signal)
    return () => {
      stop.abort()
    }
  }, [tenantId, chat, queries])
}

async function follow(chat: Apis['chat'], queries: QueryClient, stop: AbortSignal) {
  let failures = 0
  while (!stop.aborted) {
    try {
      await listen(chat, stop, (event, data) => {
        failures = 0
        void queries.invalidateQueries({ queryKey: [CHAT, 'list'] })
        const id = event === 'changed' ? conversationOf(data) : null
        void queries.invalidateQueries({ queryKey: id ? oneKey(id) : [CHAT, 'one'] })
      })
    } catch {
      // Without a connection there is nothing to tell the person: the pages show it themselves.
      failures++
    }
    // Not all browsers at the same moment after the service was away.
    const wait = Math.min(1000 * 2 ** failures, LONGEST_WAIT) * (0.5 + Math.random() / 2)
    await pause(wait, stop)
  }
}

/** Until the stream ends, which is normal, or breaks, which throws. */
async function listen(
  chat: Apis['chat'],
  stop: AbortSignal,
  tell: (event: string, data: string) => void,
) {
  const silent = new AbortController()
  let timer = setTimeout(() => {
    silent.abort()
  }, SILENCE)
  const offline = () => {
    silent.abort()
  }
  window.addEventListener('offline', offline)
  try {
    const { data, response } = await chat.GET('/v1/stream', {
      parseAs: 'stream',
      signal: AbortSignal.any([stop, silent.signal]),
    })
    if (!response.ok || !data) throw new ApiError(response.status, undefined)
    const reader = (data as ReadableStream<Uint8Array>).getReader()
    const decoder = new TextDecoder()
    let rest = ''
    for (;;) {
      const { done, value } = await reader.read()
      if (done) return
      clearTimeout(timer)
      timer = setTimeout(() => {
        silent.abort()
      }, SILENCE)
      const events = (rest + decoder.decode(value, { stream: true })).split('\n\n')
      rest = events.pop() ?? ''
      for (const event of events) {
        const line = (name: string) =>
          event
            .split('\n')
            .find((one) => one.startsWith(`${name}: `))
            ?.slice(name.length + 2)
        const name = line('event')
        if (name) tell(name, line('data') ?? '')
      }
    }
  } finally {
    clearTimeout(timer)
    window.removeEventListener('offline', offline)
  }
}

function conversationOf(data: string): string | null {
  const { conversationId } = JSON.parse(data) as { conversationId: string | null }
  return conversationId
}

/** Ends early when the network is back or nobody listens any more. */
function pause(milliseconds: number, stop: AbortSignal) {
  return new Promise<void>((resolve) => {
    // Whoever stopped before does not say so again.
    if (stop.aborted) {
      resolve()
      return
    }
    const done = () => {
      clearTimeout(timer)
      window.removeEventListener('online', done)
      stop.removeEventListener('abort', done)
      resolve()
    }
    const timer = setTimeout(done, milliseconds)
    window.addEventListener('online', done)
    stop.addEventListener('abort', done)
  })
}
