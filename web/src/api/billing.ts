import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { leaveTo } from '@/lib/leave'
import { useAttempt } from './attempt'
import { accepted, answer, retryLost, type NewProduct, type Plan } from './client'
import { useApis } from './context'

const BILLING = 'billing'

function useChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [BILLING] }),
  })
}

/** For requests that must not happen twice; `send` gets the key for its input. */
function useOnce<Input, Result>(
  send: (input: Input, header: { 'Idempotency-Key': string }) => Promise<Result>,
) {
  const attempt = useAttempt()
  return useChange(async (input: Input) => {
    const result = await send(input, { 'Idempotency-Key': attempt.keyFor(input) })
    attempt.done()
    return result
  })
}

/** The provider sent the person back, and its news arrives within moments. Then no longer. */
const soon = (arriving: boolean, { dataUpdateCount }: { dataUpdateCount: number }) =>
  arriving && dataUpdateCount < 20 ? 3000 : false

const path = (id: string) => ({ params: { path: { id } } })

export function useShop() {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'shop'],
    queryFn: async ({ signal }) => answer(await billing.GET('/v1/shop', { signal })),
  })
}

export function useAddProduct() {
  const { billing } = useApis()
  return useOnce(async (body: NewProduct, header) => {
    answer(await billing.POST('/v1/products', { params: { header }, body }))
  })
}

export function useArchiveProduct() {
  const { billing } = useApis()
  return useChange(async (id: string) => {
    accepted(await billing.DELETE('/v1/products/{id}', path(id)))
  })
}

/** Leads to the page on which the person pays. */
export function useBuy() {
  const { billing } = useApis()
  return useOnce(async (productId: string, header) => {
    const { url } = answer(
      await billing.POST('/v1/purchases', { params: { header }, body: { productId } }),
    )
    leaveTo(url)
  })
}

/** `arriving`: a payment was just made, and its credits come with the news from the provider. */
export function useMyCredits(arriving = false) {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'credits', 'mine'],
    queryFn: async ({ signal }) => answer(await billing.GET('/v1/me/credits', { signal })),
    refetchInterval: ({ state }) => soon(arriving, state),
  })
}

export function useMyMemberships(arriving = false) {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'memberships'],
    queryFn: async ({ signal }) =>
      answer(await billing.GET('/v1/me/memberships', { signal })).items,
    refetchInterval: ({ state }) => soon(arriving, state),
  })
}

export function useEndMembership() {
  const { billing } = useApis()
  return useChange(async (id: string) => {
    accepted(await billing.DELETE('/v1/me/memberships/{id}', path(id)))
  })
}

export function useMyInvoices() {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'invoices'],
    queryFn: async ({ signal }) => answer(await billing.GET('/v1/me/invoices', { signal })).items,
  })
}

export function useCreditsOf(person: string) {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'credits', person],
    queryFn: async ({ signal }) =>
      answer(await billing.GET('/v1/people/{id}/credits', { ...path(person), signal })),
  })
}

export function useGiveCredits(person: string) {
  const { billing } = useApis()
  return useOnce(async (body: { credits: number; validDays: number }, header) => {
    const params = { path: { id: person }, header }
    accepted(await billing.POST('/v1/people/{id}/credits', { params, body }))
  })
}

export function useAccount(arriving = false) {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'account'],
    queryFn: async ({ signal }) => answer(await billing.GET('/v1/account', { signal })).state,
    refetchInterval: ({ state }) => soon(arriving && state.data !== 'READY', state),
  })
}

export function useOnboard() {
  const { billing } = useApis()
  return useChange(async () => {
    leaveTo(answer(await billing.POST('/v1/account/onboarding')).url)
  })
}

export function usePlatformPlan(arriving = false) {
  const { billing } = useApis()
  return useQuery({
    queryKey: [BILLING, 'plan'],
    queryFn: async ({ signal }) => answer(await billing.GET('/v1/plan', { signal })),
    refetchInterval: ({ state }) => soon(arriving && !state.data?.status, state),
  })
}

export function useChoosePlan() {
  const { billing } = useApis()
  return useOnce(async (plan: Plan, header) => {
    const { url } = answer(
      await billing.POST('/v1/plan/changes', { params: { header }, body: { plan } }),
    )
    if (url) leaveTo(url)
  })
}

export function useEndPlan() {
  const { billing } = useApis()
  return useChange(async () => {
    accepted(await billing.DELETE('/v1/plan'))
  })
}

export function usePurchases() {
  const { billing } = useApis()
  return useInfiniteQuery({
    queryKey: [BILLING, 'purchases'],
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) => {
      const query = pageParam ? { cursor: pageParam } : {}
      return answer(await billing.GET('/v1/purchases', { params: { query }, signal }))
    },
    getNextPageParam: (page) => page.next,
  })
}

export function useRefund() {
  const { billing } = useApis()
  return useChange(async (id: string) => {
    accepted(await billing.POST('/v1/purchases/{id}/refund', path(id)))
  })
}

const DAY = 86_400_000

/** Compares the last days with what the payment provider says. */
export function useReconcile() {
  const { billing } = useApis()
  return useChange(async (days: number) => {
    const now = Date.now()
    const [from, to] = [now - days * DAY, now].map((at) => new Date(at).toISOString())
    const body = { from: from ?? '', to: to ?? '' }
    return answer(await billing.POST('/v1/reconciliations', { body }))
  })
}
