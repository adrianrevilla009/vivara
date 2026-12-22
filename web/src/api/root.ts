import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import { accepted, answer, retryLost, type CreateTenant, type Plan, type Tenant } from './client'
import { useApis } from './context'

const TENANTS = ['tenants']

export function useTenants() {
  const { tenant } = useApis()
  return useInfiniteQuery({
    queryKey: TENANTS,
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await tenant.GET('/v1/root/tenants', {
          params: { query: pageParam ? { cursor: pageParam } : {} },
          signal,
        }),
      ),
    getNextPageParam: (page) => page.next,
  })
}

export function useCreateTenant() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  const attempt = useAttempt()
  return useMutation({
    mutationFn: async (body: CreateTenant) => {
      const params = { header: { 'Idempotency-Key': attempt.keyFor(body) } }
      const created = answer(await tenant.POST('/v1/root/tenants', { params, body }))
      attempt.done()
      return created
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: TENANTS }),
  })
}

export function useChangeTenant() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (change: { id: string; status?: Tenant['status']; plan?: Plan }) => {
      const params = { path: { id: change.id } }
      if (change.status) {
        const body = { status: change.status }
        accepted(await tenant.PUT('/v1/root/tenants/{id}/status', { params, body }))
      }
      if (change.plan) {
        const body = { plan: change.plan }
        accepted(await tenant.PUT('/v1/root/tenants/{id}/plan', { params, body }))
      }
    },
    onSettled: () => queries.invalidateQueries({ queryKey: TENANTS }),
  })
}

export function useInviteAdmin(id: string) {
  const { tenant } = useApis()
  const attempt = useAttempt()
  return useMutation({
    mutationFn: async (email: string) => {
      const header = { 'Idempotency-Key': attempt.keyFor(email) }
      const invited = answer(
        await tenant.POST('/v1/root/tenants/{id}/admin-invitations', {
          params: { path: { id }, header },
          body: { email },
        }),
      )
      attempt.done()
      return invited
    },
    retry: retryLost,
  })
}
