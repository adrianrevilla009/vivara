import createClient, { type Client } from 'openapi-fetch'
import type { UserManager } from 'oidc-client-ts'
import { tracingMiddleware } from '@/telemetry/telemetry'
import type { paths as ReferencePaths, components } from './reference.gen'

export type ReferenceApi = Client<ReferencePaths>
export type Problem = components['schemas']['Problem']
export type Item = components['schemas']['Item']
export type ItemPage = components['schemas']['ItemPage']

type Session = Pick<UserManager, 'getUser' | 'removeUser'>

export function createReferenceApi(session: Session): ReferenceApi {
  const client = createClient<ReferencePaths>({
    baseUrl: `${window.location.origin}/api/reference`,
    fetch: (request) => globalThis.fetch(request),
  })
  client.use(tracingMiddleware(), {
    async onRequest({ request }) {
      const user = await session.getUser()
      if (user) request.headers.set('Authorization', `Bearer ${user.access_token}`)
      return request
    },
    async onResponse({ response }) {
      // The session has ended: forget the token, which brings back the sign-in page.
      if (response.status === 401) await session.removeUser()
    },
  })
  return client
}

/** A refused request, with the problem document when the service sent one. */
export class ApiError extends Error {
  readonly status: number
  readonly problem: Problem | undefined

  constructor(status: number, body: unknown) {
    const problem = isProblem(body) ? body : undefined
    super(problem?.code ?? `HTTP ${status}`)
    this.status = status
    this.problem = problem
  }
}

function isProblem(body: unknown): body is Problem {
  return typeof body === 'object' && body !== null && 'code' in body && 'status' in body
}

/** Unwraps an answer of the client; a refusal becomes an ApiError for TanStack Query. */
export function answer<T>(result: { data?: T; error?: unknown; response: Response }): T {
  if (!result.response.ok || result.data === undefined) {
    throw new ApiError(result.response.status, result.error)
  }
  return result.data
}
