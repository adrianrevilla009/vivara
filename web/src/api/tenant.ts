import {
  keepPreviousData,
  skipToken,
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query'
import { useAttempt } from './attempt'
import { accepted, answer, retryLost, type Role } from './client'
import { useApis } from './context'

const MEMBERS = ['members']
const INVITATIONS = ['invitations']

export function useMyTenants() {
  const { tenant } = useApis()
  return useQuery({
    queryKey: ['my-tenants'],
    queryFn: async ({ signal }) => answer(await tenant.GET('/v1/me/tenants', { signal })).items,
  })
}

/** The active tenant and how much of its plan is used. */
export function useOverview() {
  const { tenant } = useApis()
  return useQuery({
    queryKey: [...MEMBERS, 'overview'],
    queryFn: async ({ signal }) => answer(await tenant.GET('/v1/tenant', { signal })),
  })
}

export function useMembers() {
  const { tenant } = useApis()
  return useInfiniteQuery({
    queryKey: [...MEMBERS, 'list'],
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await tenant.GET('/v1/members', {
          params: { query: pageParam ? { cursor: pageParam } : {} },
          signal,
        }),
      ),
    getNextPageParam: (page) => page.next,
  })
}

/** Members with a text in their name or address. */
export function useMemberSearch(text: string) {
  const { tenant } = useApis()
  return useQuery({
    queryKey: [...MEMBERS, 'search', text],
    queryFn:
      text.length < 2
        ? skipToken
        : async ({ signal }) =>
            answer(
              await tenant.GET('/v1/members', {
                params: { query: { q: text, limit: 10 } },
                signal,
              }),
            ).items,
    placeholderData: keepPreviousData,
  })
}

/** Names by person, for services that know people only by their id. */
export function useNames(people: string[]) {
  const { tenant } = useApis()
  const wanted = [...new Set(people)].sort()
  return useQuery({
    queryKey: [...MEMBERS, 'names', wanted],
    queryFn: async ({ signal }) => {
      const names = new Map<string, string>()
      for (let i = 0; i < wanted.length; i += 100) {
        const query = { person: wanted.slice(i, i + 100), limit: 100 }
        const found = answer(await tenant.GET('/v1/members', { params: { query }, signal }))
        for (const { personId, name, email } of found.items) names.set(personId, name ?? email)
      }
      return names
    },
    placeholderData: keepPreviousData,
  })
}

export function useInvitations() {
  const { tenant } = useApis()
  return useInfiniteQuery({
    queryKey: INVITATIONS,
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await tenant.GET('/v1/invitations', {
          params: { query: pageParam ? { cursor: pageParam } : {} },
          signal,
        }),
      ),
    getNextPageParam: (page) => page.next,
  })
}

export function useInvite() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  const attempt = useAttempt()
  return useMutation({
    mutationFn: async (invitation: { email: string; role: Role }) => {
      const params = { header: { 'Idempotency-Key': attempt.keyFor(invitation) } }
      const invited = answer(await tenant.POST('/v1/invitations', { params, body: invitation }))
      attempt.done()
      return invited
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: INVITATIONS }),
  })
}

export function useRevoke() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (id: string) => {
      accepted(await tenant.DELETE('/v1/invitations/{id}', { params: { path: { id } } }))
    },
    onSettled: () => queries.invalidateQueries({ queryKey: INVITATIONS }),
  })
}

export function useChangeRole() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, role }: { id: string; role: Role }) => {
      const params = { path: { id } }
      accepted(await tenant.PUT('/v1/members/{id}/role', { params, body: { role } }))
    },
    onSettled: () => queries.invalidateQueries({ queryKey: MEMBERS }),
  })
}

export function useRemoveMember() {
  const { tenant } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (id: string) => {
      accepted(await tenant.DELETE('/v1/members/{id}', { params: { path: { id } } }))
    },
    onSettled: () => queries.invalidateQueries({ queryKey: MEMBERS }),
  })
}

export function useAcceptInvitation() {
  const { tenant } = useApis()
  return useMutation({
    // Accepting twice is harmless: the service finds the person inside already.
    mutationFn: async (token: string) =>
      answer(await tenant.POST('/v1/invitations/accept', { body: { token } })),
    retry: retryLost,
  })
}
