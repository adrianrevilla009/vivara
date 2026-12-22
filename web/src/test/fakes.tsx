import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import type { ReactNode } from 'react'
import { vi } from 'vitest'
import { createReferenceApi, type Item } from '@/api/client'
import { ReferenceApiContext } from '@/api/context'

export const session = () => ({
  getUser: vi.fn().mockResolvedValue({ access_token: 'token-1' }),
  removeUser: vi.fn().mockResolvedValue(undefined),
})

export const json = (body: unknown, status = 200, type = 'application/json') =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': type } })

export const item = (name: string, id: string = crypto.randomUUID()): Item => ({
  id,
  name,
  registeredAt: '2026-12-01T10:30:00Z',
})

/** Answers every request of the page; returns the mock, so tests can read what was sent. */
export function stubApi(handler: (request: Request) => Response | Promise<Response>) {
  const fetch = vi.fn(async (request: Request) => handler(request))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

export function renderWithApi(ui: ReactNode, api = createReferenceApi(session())) {
  return render(
    <ReferenceApiContext value={api}>
      <QueryClientProvider
        client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
      >
        {ui}
      </QueryClientProvider>
    </ReferenceApiContext>,
  )
}
