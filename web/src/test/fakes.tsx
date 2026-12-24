import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import type { ReactNode } from 'react'
import { vi } from 'vitest'
import { createApis, type Consent, type Item } from '@/api/client'
import { ApisContext } from '@/api/context'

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

export const consent = (purpose: Consent['purpose'], inForce: boolean): Consent => ({
  purpose,
  required: purpose === 'TERMS' || purpose === 'PRIVACY_POLICY',
  currentVersion: 1,
  inForce,
  decidedAt: inForce ? '2026-12-01T10:30:00Z' : null,
})

/** A person who has agreed to everything that is required. */
export const me = (inForce = true) => ({
  id: '0194d3f0-0000-7000-8000-00000000000a',
  consents: [
    consent('TERMS', inForce),
    consent('PRIVACY_POLICY', inForce),
    consent('HEALTH_DATA', false),
    consent('MARKETING', false),
  ],
})

/**
 * Answers by `METHOD /path` without `/api` and query; the rest is not found.
 * Returns what was sent: `METHOD /path`, the query and the body.
 */
export function stubRoutes(
  routes: Record<
    string,
    (body: unknown, query: URLSearchParams, signal: AbortSignal) => Response | Promise<Response>
  >,
) {
  const sent: { to: string; query?: string; body: unknown; key: string | null }[] = []
  stubApi(async (request) => {
    const { pathname, searchParams } = new URL(request.url)
    const to = `${request.method} ${pathname.replace('/api', '')}`
    const text = await request.text()
    const body: unknown = text ? JSON.parse(text) : undefined
    const query = searchParams.toString()
    const key = request.headers.get('Idempotency-Key')
    sent.push({ to, ...(query && { query }), body, key })
    return routes[to]?.(body, searchParams, request.signal) ?? problem(404, 'platform.not-found')
  })
  return sent
}

export const problem = (status: number, code: string) =>
  json({ type: 'about:blank', title: code, status, code }, status, 'application/problem+json')

export const noContent = () => new Response(null, { status: 204 })

/** Answers every request of the page; returns the mock, so tests can read what was sent. */
export function stubApi(handler: (request: Request) => Response | Promise<Response>) {
  const fetch = vi.fn(async (request: Request) => handler(request))
  vi.stubGlobal('fetch', fetch)
  return fetch
}

export function renderWithApi(ui: ReactNode, api = createApis(session())) {
  return render(
    <ApisContext value={api}>
      <QueryClientProvider
        client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
      >
        {ui}
      </QueryClientProvider>
    </ApisContext>,
  )
}
