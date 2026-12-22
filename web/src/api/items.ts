import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useAttempt } from './attempt'
import { answer, retryLost } from './client'
import { useApis } from './context'

const PAGE_SIZE = 20
const LIST = ['items']

export function useItems() {
  const api = useApis().reference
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
  const api = useApis().reference
  const queries = useQueryClient()
  const attempt = useAttempt()

  return useMutation({
    mutationFn: async (name: string) => {
      const registered = answer(
        await api.POST('/v1/items', {
          params: { header: { 'Idempotency-Key': attempt.keyFor(name) } },
          body: { name },
        }),
      )
      attempt.done()
      return registered
    },
    retry: retryLost,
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
