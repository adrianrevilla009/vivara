import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import { accepted, answer, retryLost, type NewApiKey, type NewWebhook } from './client'
import { useApis } from './context'

const INTEGRATION = 'integration'
const path = (id: string) => ({ params: { path: { id } } })

function useChange<Input, Result>(change: (input: Input) => Promise<Result>) {
  const queries = useQueryClient()
  return useMutation({
    mutationFn: change,
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: [INTEGRATION] }),
  })
}

export function useApiKeys() {
  const { integration } = useApis()
  return useQuery({
    queryKey: [INTEGRATION, 'keys'],
    queryFn: async ({ signal }) => answer(await integration.GET('/v1/api-keys', { signal })).items,
  })
}

/** The answer has the secret, which nobody can read again. */
export function useCreateApiKey() {
  const { integration } = useApis()
  const attempt = useAttempt()
  return useChange(async (body: NewApiKey) => {
    const header = { 'Idempotency-Key': attempt.keyFor(body) }
    const made = answer(await integration.POST('/v1/api-keys', { params: { header }, body }))
    attempt.done()
    return made
  })
}

export function useEndApiKey() {
  const { integration } = useApis()
  return useChange(async (id: string) => {
    accepted(await integration.DELETE('/v1/api-keys/{id}', path(id)))
  })
}

export function useWebhooks() {
  const { integration } = useApis()
  return useQuery({
    queryKey: [INTEGRATION, 'webhooks'],
    queryFn: async ({ signal }) => answer(await integration.GET('/v1/webhooks', { signal })).items,
  })
}

/** The answer has the secret, which nobody can read again. */
export function useAddWebhook() {
  const { integration } = useApis()
  const attempt = useAttempt()
  return useChange(async (body: NewWebhook) => {
    const header = { 'Idempotency-Key': attempt.keyFor(body) }
    const made = answer(await integration.POST('/v1/webhooks', { params: { header }, body }))
    attempt.done()
    return made
  })
}

export function useRemoveWebhook() {
  const { integration } = useApis()
  return useChange(async (id: string) => {
    accepted(await integration.DELETE('/v1/webhooks/{id}', path(id)))
  })
}

export function useSwitchOnWebhook() {
  const { integration } = useApis()
  return useChange(async (id: string) => {
    accepted(await integration.POST('/v1/webhooks/{id}/activation', path(id)))
  })
}

export function useDeliveries(webhook: string) {
  const { integration } = useApis()
  return useQuery({
    queryKey: [INTEGRATION, 'deliveries', webhook],
    queryFn: async ({ signal }) =>
      answer(await integration.GET('/v1/webhooks/{id}/deliveries', { ...path(webhook), signal }))
        .items,
    refetchInterval: 10_000,
  })
}

export function useSendAgain() {
  const { integration } = useApis()
  return useChange(async (id: string) => {
    accepted(await integration.POST('/v1/deliveries/{id}/redelivery', path(id)))
  })
}
