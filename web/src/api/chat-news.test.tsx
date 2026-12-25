import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { renderHook } from '@testing-library/react'
import type { ReactNode } from 'react'
import { expect, test, vi } from 'vitest'
import { useChatNews } from './chat-news'
import type { Apis } from './client'
import { ApisContext } from './context'

test('nothing goes on after nobody listens any more', async () => {
  vi.useFakeTimers()
  try {
    // A stream that says nothing and breaks when it is given up.
    const GET = vi.fn(
      (_: string, { signal }: { signal: AbortSignal }) =>
        new Promise((_, reject) => {
          signal.addEventListener('abort', () => {
            reject(new Error('aborted'))
          })
        }),
    )
    const apis = { chat: { GET } } as unknown as Apis
    const queries = new QueryClient()
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={queries}>
        <ApisContext value={apis}>{children}</ApisContext>
      </QueryClientProvider>
    )
    const { unmount } = renderHook(
      () => {
        useChatNews('a-tenant')
      },
      { wrapper },
    )
    expect(GET).toHaveBeenCalledOnce()

    unmount()
    await vi.advanceTimersByTimeAsync(0)

    expect(vi.getTimerCount()).toBe(0)
    await vi.advanceTimersByTimeAsync(60_000)
    expect(GET).toHaveBeenCalledOnce()
  } finally {
    vi.useRealTimers()
  }
})
