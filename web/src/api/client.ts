import createClient, { type Client } from 'openapi-fetch'
import type { UserManager } from 'oidc-client-ts'
import { tracingMiddleware } from '@/telemetry/telemetry'
import type { paths as BillingPaths, components as Billing } from './billing.gen'
import type { paths as BookingPaths, components as Booking } from './booking.gen'
import type { paths as ChatPaths, components as Chat } from './chat.gen'
import type { paths as FoodPaths, components as Foods } from './food-catalog.gen'
import type { paths as IdentityPaths, components as Identity } from './identity.gen'
import type { paths as NotificationPaths, components as Notification } from './notification.gen'
import type { paths as NutritionPaths, components as Nutrition } from './nutrition.gen'
import type { paths as PhotoPaths, components as Photos } from './photo-analysis.gen'
import type { paths as QueryPaths, components as Query } from './query-service.gen'
import type { paths as ReferencePaths, components } from './reference.gen'
import type { paths as TenantPaths, components as Tenancy } from './tenant.gen'
import type { paths as TrainingPaths, components as Training } from './training.gen'
import type { paths as SessionPaths, components as Sessions } from './video-sessions.gen'

export interface Apis {
  reference: Client<ReferencePaths>
  tenant: Client<TenantPaths>
  identity: Client<IdentityPaths>
  foods: Client<FoodPaths>
  nutrition: Client<NutritionPaths>
  photos: Client<PhotoPaths>
  query: Client<QueryPaths>
  billing: Client<BillingPaths>
  booking: Client<BookingPaths>
  notification: Client<NotificationPaths>
  sessions: Client<SessionPaths>
  chat: Client<ChatPaths>
  training: Client<TrainingPaths>
}
export type Problem = components['schemas']['Problem']
export type Item = components['schemas']['Item']
export type ItemPage = components['schemas']['ItemPage']
export type Role = Tenancy['schemas']['Role']
export type Plan = Tenancy['schemas']['Plan']
export type Tenant = Tenancy['schemas']['Tenant']
export type CreateTenant = Tenancy['schemas']['CreateTenant']
export type Purpose = Identity['schemas']['Purpose']
export type Consent = Identity['schemas']['Consent']
export type Food = Foods['schemas']['Food']
export type AddFood = Foods['schemas']['AddFood']
export type Meal = Nutrition['schemas']['Meal']
export type Day = Nutrition['schemas']['Day']
export type Entry = Nutrition['schemas']['Entry']
export type FoodAmount = Nutrition['schemas']['FoodAmount']
export type LogFood = Nutrition['schemas']['LogFood']
export type ChangeEntry = Nutrition['schemas']['ChangeEntry']
export type Goal = Nutrition['schemas']['Goal']
export type Measures = Nutrition['schemas']['Measures']
export type NewRecipe = Nutrition['schemas']['NewRecipe']
export type RecipeSummary = Nutrition['schemas']['RecipeSummary']
export type Member = Tenancy['schemas']['Member']
export type GymClass = Booking['schemas']['Class']
export type ListEntry = Booking['schemas']['ClassList']['items'][number]
export type Place = Booking['schemas']['Location']
export type ClassType = Booking['schemas']['ClassType']
export type NewClassType = Booking['schemas']['NewClassType']
export type PlanClass = Booking['schemas']['PlanClass']
export type PlanWeeklyClass = Booking['schemas']['PlanWeeklyClass']
export type Policy = Booking['schemas']['Policy']
export type Preferences = Notification['schemas']['Preferences']
export type Product = Billing['schemas']['Product']
export type NewProduct = Billing['schemas']['NewProduct']
export type Credits = Billing['schemas']['Credits']
export type Invoice = Billing['schemas']['Invoice']
export type Analysis = Photos['schemas']['Analysis']
export type Candidate = Photos['schemas']['Candidate']
export type Eaten = Photos['schemas']['Eaten']
export type Appointment = Sessions['schemas']['Appointment']
export type Offer = Sessions['schemas']['Offer']
export type Summary = Sessions['schemas']['Summary']
export type Ticket = NonNullable<Sessions['schemas']['Ticket']['ticket']>
export type Conversation = Chat['schemas']['Conversation']
export type Message = Chat['schemas']['Message']
export type ChatPerson = Chat['schemas']['Person']
export type Report = Chat['schemas']['Reports']['items'][number]
export type Exercise = Training['schemas']['Exercise']
export type NewExercise = Training['schemas']['NewExercise']
export type WorkSet = Training['schemas']['Set']
export type Workout = Training['schemas']['Workout']
export type NewWorkout = Training['schemas']['NewWorkout']
export type BestSet = Training['schemas']['Record']
export type Program = Training['schemas']['Program']
export type NewProgram = Training['schemas']['NewProgram']
export type TrainingSession = Training['schemas']['Session']
export type PlannedWork = Training['schemas']['Work']
export type MyProgram = Training['schemas']['MyPrograms']['items'][number]
export type Scoring = Training['schemas']['Scoring']
export type NewWod = Training['schemas']['NewWod']
export type Wod = Training['schemas']['Wod']
export type NewResult = Training['schemas']['NewResult']
export type NewBenchmarkResult = Training['schemas']['NewBenchmarkResult']
export type Result = Training['schemas']['Result']
export type FigureKind = Training['schemas']['FigureKind']
export type Overview = Query['schemas']['Overview']

type Session = Pick<UserManager, 'getUser' | 'removeUser'>

export function createApis(session: Session): Apis {
  return {
    reference: createApi<ReferencePaths>(session, 'reference'),
    tenant: createApi<TenantPaths>(session, 'tenant'),
    identity: createApi<IdentityPaths>(session, 'identity'),
    foods: createApi<FoodPaths>(session, 'food-catalog'),
    nutrition: createApi<NutritionPaths>(session, 'nutrition'),
    photos: createApi<PhotoPaths>(session, 'photo-analysis'),
    query: createApi<QueryPaths>(session, 'query-service'),
    billing: createApi<BillingPaths>(session, 'billing'),
    booking: createApi<BookingPaths>(session, 'booking'),
    notification: createApi<NotificationPaths>(session, 'notification'),
    sessions: createApi<SessionPaths>(session, 'video-sessions'),
    chat: createApi<ChatPaths>(session, 'chat'),
    training: createApi<TrainingPaths>(session, 'training'),
  }
}

function createApi<Paths extends object>(session: Session, service: string): Client<Paths> {
  const client = createClient<Paths>({
    baseUrl: `${window.location.origin}/api/${service}`,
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

/** Like `answer`, for operations that return nothing. */
export function accepted(result: { error?: unknown; response: Response }): void {
  if (!result.response.ok) throw new ApiError(result.response.status, result.error)
}

/** A refusal stays a refusal; only lost connections are worth another try. */
export const retryLost = (count: number, error: Error) => count < 2 && !(error instanceof ApiError)
