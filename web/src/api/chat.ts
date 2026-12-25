import {
  useInfiniteQuery,
  useMutation,
  useMutationState,
  useQuery,
  useQueryClient,
  type Mutation,
  type QueryClient,
} from '@tanstack/react-query'
import { useAttempt } from './attempt'
import {
  accepted,
  answer,
  ApiError,
  retryLost,
  type Apis,
  type ChatPerson,
  type Conversation,
  type Message,
} from './client'
import { useApis } from './context'

export const CHAT = 'chat'
const LIST = [CHAT, 'list']
const REPORTS = [CHAT, 'reports']
export const oneKey = (id: string) => [CHAT, 'one', id]

/** Once in a while, for whoever cannot hold a stream open. */
const LOOK_AGAIN = 60_000
const PAGE = 100

const path = (id: string) => ({ params: { path: { id } } })

/** A conversation and the messages that were loaded: always a stretch without gaps up to the last one. */
export interface Loaded {
  conversation: Conversation
  messages: Message[]
}

export function useConversations() {
  const { chat } = useApis()
  return useInfiniteQuery({
    queryKey: LIST,
    queryFn: async ({ pageParam, signal }) =>
      answer(
        await chat.GET('/v1/conversations', {
          params: { query: pageParam ? { cursor: pageParam } : {} },
          signal,
        }),
      ),
    initialPageParam: null as string | null,
    getNextPageParam: ({ next }) => next,
    refetchInterval: LOOK_AGAIN,
  })
}

/** Messages in the latest conversations that the person has not read. */
export function useUnread(): number {
  const { data } = useConversations()
  return data?.pages.flatMap(({ items }) => items).reduce((sum, one) => sum + one.unread, 0) ?? 0
}

/** Stands for the author of a message whose account was deleted. */
export const NOBODY = '00000000-0000-0000-0000-000000000000'
const ERASED = '-'

/** The title of a group, or who the other person is; `former` stands for a deleted account. */
export const nameOf = (
  { title, members }: Conversation,
  person: string | undefined,
  former: string,
) => {
  const name = title ?? members.find(({ personId }) => personId !== person)?.name ?? ERASED
  return name === ERASED ? former : name
}

/** Both without gaps; where they overlap, the later one counts. */
export function merged(before: Message[], after: Message[]): Message[] {
  const all = new Map([...before, ...after].map((message) => [message.number, message]))
  return [...all.values()].sort((a, b) => a.number - b.number)
}

async function since(chat: Apis['chat'], id: string, last: number, signal: AbortSignal) {
  const all: Message[] = []
  for (;;) {
    const query = { after: all.at(-1)?.number ?? last, limit: PAGE }
    const { items } = answer(
      await chat.GET('/v1/conversations/{id}/messages', {
        params: { path: { id }, query },
        signal,
      }),
    )
    all.push(...items)
    if (items.length < PAGE) return all
  }
}

/**
 * Asks only for what came after the messages that are there, so nothing is lost and nothing comes
 * twice, however long the connection was gone.
 */
export function useConversation(id: string) {
  const { chat } = useApis()
  const queries = useQueryClient()
  const known = () => queries.getQueryData<Loaded>(oneKey(id))
  return useQuery({
    queryKey: oneKey(id),
    queryFn: async ({ signal }): Promise<Loaded> => {
      const conversation = answer(await chat.GET('/v1/conversations/{id}', { ...path(id), signal }))
      const before = known()
      const first = before?.messages[0]
      const last = before?.messages.at(-1)
      if (!first || !last) {
        const { items } = answer(
          await chat.GET('/v1/conversations/{id}/messages', { ...path(id), signal }),
        )
        return { conversation, messages: items }
      }
      // After something was hidden, everything that is shown is read again.
      const changed = before.conversation.moderated !== conversation.moderated
      const from = changed ? first.number - 1 : last.number
      const messages = await since(chat, id, from, signal)
      // Older messages may have been loaded meanwhile.
      return { conversation, messages: merged(known()?.messages ?? [], messages) }
    },
    refetchInterval: LOOK_AGAIN,
  })
}

export function useOlder(id: string) {
  const { chat } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (before: number) =>
      answer(
        await chat.GET('/v1/conversations/{id}/messages', {
          params: { path: { id }, query: { before, limit: PAGE } },
        }),
      ).items,
    retry: retryLost,
    onSuccess: (older) => {
      queries.setQueryData<Loaded>(
        oneKey(id),
        (now) => now && { ...now, messages: merged(older, now.messages) },
      )
    },
  })
}

/** What somebody wrote. The key stays, so it arrives once however often it is sent. */
export interface Draft {
  text: string
  key: string
  /** The last message that was there when it was written. */
  after: number
}

const outbox = (id: string) => [CHAT, 'write', id]

/** The service is away or the connection is; a refusal would stay the same. */
const worthAnother = (count: number, error: Error) =>
  count < 12 && (!(error instanceof ApiError) || error.status >= 500)

/**
 * Messages leave one after another in the order they were written. They wait while there is no
 * connection, also when the person looks at another page.
 */
export function useWrite(id: string) {
  const { chat } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationKey: outbox(id),
    scope: { id: `${CHAT}-${id}` },
    gcTime: Infinity,
    retry: worthAnother,
    retryDelay: (count) => Math.min(1000 * 2 ** count, 15_000),
    mutationFn: async ({ text, key }: Draft) =>
      answer(
        await chat.POST('/v1/conversations/{id}/messages', {
          params: { path: { id }, header: { 'Idempotency-Key': key } },
          body: { text },
        }),
      ),
    onSuccess: (message) => {
      arrived(queries, id, message)
      void queries.invalidateQueries({ queryKey: LIST })
    },
  })
}

/** Shows it at once if it is the next one; otherwise the messages between are fetched first. */
function arrived(queries: QueryClient, id: string, message: Message) {
  const now = queries.getQueryData<Loaded>(oneKey(id))
  if (now && (now.messages.at(-1)?.number ?? 0) + 1 >= message.number) {
    queries.setQueryData<Loaded>(oneKey(id), {
      ...now,
      messages: merged(now.messages, [message]),
    })
  } else {
    void queries.invalidateQueries({ queryKey: oneKey(id) })
  }
}

export interface Unsent extends Draft {
  /** Null while it is still on its way. */
  error: Error | null
  forget: () => void
}

/** What has not arrived yet; the news of a message can be faster than the answer to who sent it. */
export function useUnsent(id: string, messages: Message[], person: string | undefined): Unsent[] {
  const mutations = useQueryClient().getMutationCache()
  const unsent = useMutationState({
    filters: { mutationKey: outbox(id), predicate: ({ state }) => state.status !== 'success' },
    select: (mutation) => {
      const { state } = mutation as Mutation<Message, Error, Draft>
      return {
        text: state.variables?.text ?? '',
        key: state.variables?.key ?? '',
        after: state.variables?.after ?? 0,
        error: state.status === 'error' ? state.error : null,
        forget: () => {
          mutations.remove(mutation)
        },
      }
    },
  })
  const mine = messages.filter(({ authorId }) => authorId === person)
  return unsent.filter(({ text, after }) => {
    const there = mine.findIndex((one) => one.number > after && one.text === text)
    if (there >= 0) mine.splice(there, 1)
    return there < 0
  })
}

/** Says how far the person has read. Lost, it is said again with the next message. */
export function useMarkRead(id: string) {
  const { chat } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async (number: number) => {
      accepted(await chat.PUT('/v1/conversations/{id}/read', { ...path(id), body: { number } }))
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: LIST }),
  })
}

export function useReportMessage(id: string) {
  const { chat } = useApis()
  return useMutation({
    mutationFn: async ({ number, reason }: { number: number; reason: string }) => {
      accepted(
        await chat.PUT('/v1/conversations/{id}/messages/{number}/report', {
          params: { path: { id, number } },
          body: { reason },
        }),
      )
    },
    retry: retryLost,
  })
}

/** Whoever opens their messages reads them: from then on others can choose them. */
export function useReadsMessages() {
  const { chat } = useApis()
  useQuery({
    queryKey: [CHAT, 'profile'],
    queryFn: async () => {
      accepted(await chat.PUT('/v1/me/profile'))
      return true
    },
    staleTime: Infinity,
  })
}

export function usePeople() {
  const { chat } = useApis()
  return useQuery({
    queryKey: [CHAT, 'people'],
    queryFn: async ({ signal }) => answer(await chat.GET('/v1/people', { signal })).items,
  })
}

/** Begins or finds the conversation with somebody; returns its id. */
export function useWriteTo() {
  const { chat } = useApis()
  return useMutation({
    mutationFn: async ({ personId, name }: ChatPerson) =>
      answer(await chat.PUT('/v1/people/{id}/conversation', { ...path(personId), body: { name } }))
        .id,
    retry: retryLost,
  })
}

export function useBeginGroup() {
  const { chat } = useApis()
  const attempt = useAttempt()
  return useMutation({
    mutationFn: async (body: { title: string; members: ChatPerson[] }) => {
      const header = { 'Idempotency-Key': attempt.keyFor(body) }
      const { id } = answer(await chat.POST('/v1/conversations', { params: { header }, body }))
      attempt.done()
      return id
    },
    retry: retryLost,
  })
}

/** Adds somebody to a group, or takes them out of it. */
export function useChangeMember(id: string) {
  const { chat } = useApis()
  const queries = useQueryClient()
  const member = (person: string) => ({ params: { path: { id, person } } })
  return useMutation({
    mutationFn: async ({ add, remove }: { add?: ChatPerson; remove?: string }) => {
      const url = '/v1/conversations/{id}/members/{person}'
      if (add) accepted(await chat.PUT(url, { ...member(add.personId), body: { name: add.name } }))
      if (remove) accepted(await chat.DELETE(url, member(remove)))
    },
    retry: retryLost,
    onSuccess: () => queries.invalidateQueries({ queryKey: [CHAT] }),
  })
}

export function useReports() {
  const { chat } = useApis()
  return useQuery({
    queryKey: REPORTS,
    queryFn: async ({ signal }) => answer(await chat.GET('/v1/reports', { signal })).items,
  })
}

export function useDecide() {
  const { chat } = useApis()
  const queries = useQueryClient()
  return useMutation({
    mutationFn: async ({ id, hide }: { id: string; hide: boolean }) => {
      accepted(await chat.PUT('/v1/reports/{id}/decision', { ...path(id), body: { hide } }))
    },
    retry: retryLost,
    onSettled: () => queries.invalidateQueries({ queryKey: REPORTS }),
  })
}
