import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useRef } from 'react'
import { ApiError, answer } from './client'
import { useReferenceApi } from './context'

const PAGE_SIZE = 20
const LIST = ['items']

export function useItems() {
  const api = useReferenceApi()
  return useInfiniteQuery({
    queryKey: LIST,
    initialPageParam: null as string | null,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await api.GET('/v1/items', {
          params: { query: { limit: PAGE_SIZE, ...(pageParam && { cursor: pageParam }) } },
          signal,
        }),
      ),
    getNextPageParam: (page) => page.next,
  })
}

/** How often to look for a new item in the list, which follows registrations with a short delay. */
const LOOKS = 10

export function useRegisterItem(pause = 500) {
  const api = useReferenceApi()
  const queries = useQueryClient()
  // One key per item to register: sending the form again after a lost answer must not add a second one.
  const attempt = useRef<{ name: string; key: string }>(null)

  return useMutation({
    mutationFn: async (name: string) => {
      if (attempt.current?.name !== name) attempt.current = { name, key: crypto.randomUUID() }
      const registered = answer(
        await api.POST('/v1/items', {
          params: { header: { 'Idempotency-Key': attempt.current.key } },
          body: { name },
        }),
      )
      attempt.current = null
      return registered
    },
    retry: (count, error) => count < 2 && !(error instanceof ApiError),
    onSuccess: ({ id }) => {
      void (async () => {
        for (let look = 0; look < LOOKS; look++) {
          await queries.refetchQueries({ queryKey: LIST })
          const list = queries.getQueryData<{ pages: { items: { id: string }[] }[] }>(LIST)
          if (list?.pages.some((page) => page.items.some((item) => item.id === id))) return
          await new Promise((resolve) => setTimeout(resolve, pause))
        }
      })()
    },
  })
}
